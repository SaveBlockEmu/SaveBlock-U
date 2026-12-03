#include "Cafe/SaveState/Quiesce.h"
#include "Cafe/SaveState/HostCheckpoint.h"
#include "Cafe/HW/Espresso/PPCState.h"
#include "Cafe/OS/libs/coreinit/coreinit_Thread.h"
#include "Cafe/OS/libs/coreinit/coreinit_IPC.h"
#include "Cafe/OS/libs/TCL/TCL.h"
#include "Cemu/Logging/CemuLogging.h"

#include <chrono>
#include <condition_variable>
#include <map>
#include <mutex>
#include <thread>

// Declared here rather than including Latte.h, which drags in the whole GPU register and
// texture layer for two symbols.
bool Latte_GetStopSignal();
void Latte_DropCachesForStateLoad();
void Latte_CaptureGpuTexturesForState();
void Latte_DiscardCapturedGpuTextures();

namespace SaveStates
{
	void MarkHostCheckpoint(const char* label)
	{
		PPCInterpreter_t* hCPU = PPCInterpreter_getCurrentInstance();
		if (!hCPU)
			return;
		const uint32 coreIndex = hCPU->spr.UPIR;
		if (coreIndex >= 3)
			return;
		g_hostCheckpointLabel[coreIndex].store(label, std::memory_order_relaxed);
		g_hostCheckpointSeq[coreIndex].fetch_add(1, std::memory_order_relaxed);
	}

	static std::atomic<bool> s_quiesceRequested{false};
	static std::atomic<bool> s_scopeActive{false};
	static std::mutex s_barrierMutex;
	static std::condition_variable s_barrierCv;
	static uint32 s_parkedCoreCount = 0;

	// GPU thread handshake. Separate flags from the PPC barrier because the GPU parks at a
	// different kind of safe point and, unlike a core, may legitimately never reach it.
	static std::atomic<bool> s_gpuParkRequested{false};
	static std::atomic<bool> s_gpuParked{false};
	static std::atomic<bool> s_gpuCacheDropPending{false};
	// 停住的显卡线程要读回显卡画出来的贴图（Latte_CaptureGpuTexturesForState），做完后清掉
	static std::atomic<bool> s_gpuTextureCapturePending{false};

	// Generous on purpose. Leaving the barrier can involve tearing down every cached
	// texture and its renderer-side resources, which is far slower than reaching the
	// barrier was; this bound only exists so a wedged GPU cannot hang the GUI thread.
	static constexpr uint32 kGpuReleaseTimeoutMs = 10000;

	bool IsQuiesceRequested()
	{
		return s_quiesceRequested.load(std::memory_order_relaxed);
	}

	void QuiesceParkCurrentCore()
	{
		std::unique_lock lock(s_barrierMutex);
		// The request can be withdrawn between the caller's fast-path check and here
		// (e.g. a quiesce that timed out on another core).
		if (!s_quiesceRequested.load(std::memory_order_relaxed))
			return;
		s_parkedCoreCount++;
		s_barrierCv.notify_all();
		while (s_quiesceRequested.load(std::memory_order_relaxed))
			s_barrierCv.wait(lock);
		cemu_assert_debug(s_parkedCoreCount > 0);
		s_parkedCoreCount--;
		s_barrierCv.notify_all();
	}

	bool IsGpuStateWorkPending()
	{
		return s_gpuParkRequested.load(std::memory_order_relaxed) ||
			   s_gpuCacheDropPending.load(std::memory_order_relaxed);
	}

	void RequestGpuCacheDropOnRelease()
	{
		s_gpuCacheDropPending.store(true, std::memory_order_release);
	}

	void GpuHandleStateWork()
	{
		if (!IsGpuStateWorkPending())
			return;

		{
			std::unique_lock lock(s_barrierMutex);
			if (s_gpuParkRequested.load(std::memory_order_relaxed))
			{
				s_gpuParked.store(true, std::memory_order_relaxed);
				s_barrierCv.notify_all();
				while (s_gpuParkRequested.load(std::memory_order_relaxed))
				{
					// Never hold the GPU thread here across a shutdown: Latte_Stop() joins
					// this thread, so a scope that outlived its owner would deadlock the
					// emulator on exit. Waking periodically also means a missed
					// notification costs a poll interval rather than a hang.
					if (Latte_GetStopSignal())
						break;
					if (s_gpuTextureCapturePending.load(std::memory_order_acquire))
					{
						// 读回要用渲染器，耗时也长，不拿着锁做
						lock.unlock();
						Latte_CaptureGpuTexturesForState();
						lock.lock();
						s_gpuTextureCapturePending.store(false, std::memory_order_release);
						s_barrierCv.notify_all();
						continue;
					}
					s_barrierCv.wait_for(lock, std::chrono::milliseconds(20));
				}
			}
		}
		// 读回的贴图已经写进存档或撤销点
		Latte_DiscardCapturedGpuTextures();

		// Outside the lock: this is a long operation and takes renderer locks of its own.
		// It runs on the Latte thread, at a command-packet boundary, with guest memory
		// already restored -- the only point where dropping GPU caches is both safe and
		// meaningful.
		if (s_gpuCacheDropPending.exchange(false, std::memory_order_acq_rel))
			Latte_DropCachesForStateLoad();

		// Published last. ReleaseGpuThread() waits on this, so observing it false means any
		// requested cache drop has already finished.
		if (s_gpuParked.exchange(false, std::memory_order_release))
			s_barrierCv.notify_all();
	}

	const char* GetQuiesceStatusMessage(QuiesceStatus status)
	{
		switch (status)
		{
		case QuiesceStatus::Success:
			return "Success";
		case QuiesceStatus::Timeout:
			return "Timed out waiting for all CPU cores to reach a safe point";
		case QuiesceStatus::SchedulerNotRunning:
			return "No title is running";
		case QuiesceStatus::CalledFromSchedulerThread:
			return "Internal error: state operation requested from a scheduler thread";
		case QuiesceStatus::Reentrant:
			return "Another save state operation is already in progress";
		case QuiesceStatus::IpcBusy:
			return "The game is waiting for the system to answer a request. Try again in a moment";
		case QuiesceStatus::ThreadsBusy:
			return "The game is in the middle of a system call that a state cannot hold. Try again in a moment";
		case QuiesceStatus::GpuBusy:
			return "The graphics thread did not stop in time. Try again in a moment";
		}
		return "Unknown error";
	}

	// Drain the GPU command ring.
	//
	// Parking the PPC cores stops new submissions, but the Latte thread keeps running and
	// keeps consuming. Waiting for the ring to empty means a state is only ever captured
	// at a point where the GPU has caught up with the CPU, so the host-side read/write
	// cursors agree and can be restored as "empty" rather than mid-stream.
	//
	// This is best effort: a title whose GPU is blocked on something the parked cores were
	// meant to provide will not drain. We log and continue rather than making saving
	// impossible, since the failure mode is a torn GPU state rather than a broken snapshot
	// of guest memory.
	// Asks every scheduler core to park at the barrier and waits until they have
	static bool ParkAllCores(uint32 coreCount, std::chrono::steady_clock::time_point deadline)
	{
		{
			std::unique_lock lock(s_barrierMutex);
			cemu_assert_debug(s_parkedCoreCount == 0);
			s_quiesceRequested.store(true, std::memory_order_relaxed);
		}
		// A core sitting in g_coreRunQueueThreadCount[].waitUntilNonZero() has no
		// runnable thread and would never reach the barrier on its own. This is the
		// same wake-up trick OSSchedulerEnd() uses to shut the scheduler down.
		coreinit::__OSQuiesceWakeCores();
		std::unique_lock lock(s_barrierMutex);
		return s_barrierCv.wait_until(lock, deadline, [coreCount] { return s_parkedCoreCount >= coreCount; });
	}

	static void DrainGpuRingBuffer(uint32 timeoutMs)
	{
		const auto deadline = std::chrono::steady_clock::now() + std::chrono::milliseconds(timeoutMs);
		while (!TCL::TCLGPUIsRingBufferEmpty())
		{
			if (std::chrono::steady_clock::now() >= deadline)
			{
				cemuLog_log(LogType::Force, "Save state: GPU command ring did not drain within {}ms", timeoutMs);
				return;
			}
			std::this_thread::yield();
		}
	}

	QuiesceScope::QuiesceScope(Purpose purpose, uint32 timeoutMs)
	{
		if (!coreinit::OSIsSchedulerActive())
		{
			m_status = QuiesceStatus::SchedulerNotRunning;
			return;
		}
		// Parking is done BY the scheduler cores, so a scheduler thread waiting for all
		// cores to park would be waiting for itself.
		if (coreinit::__OSIsCurrentThreadScheduler())
		{
			m_status = QuiesceStatus::CalledFromSchedulerThread;
			return;
		}
		if (s_scopeActive.exchange(true))
		{
			m_status = QuiesceStatus::Reentrant;
			return;
		}

		const uint32 coreCount = (uint32)coreinit::OSGetSchedulerThreadCount();
		if (coreCount == 0)
		{
			s_scopeActive.store(false);
			m_status = QuiesceStatus::SchedulerNotRunning;
			return;
		}

		// The cores are parked, then the world is checked; if it is not at a point a state can be
		// taken from, the cores run on briefly and the check repeats.
		//
		// IOSU runs on host threads of its own and writes each reply into guest memory, and its
		// side of a request lives in host memory a state does not contain. So no request may be
		// waiting for IOSU: then nothing writes into guest memory while it is captured or
		// replaced, and no restored thread waits for a reply that will never come.
		//
		// Every guest thread inside an HLE call must also be at a point a load can restart it
		// from (__OSAreThreadsAtRestartableState). A thread that has done part of a call's work
		// and is about to do the rest, or that runs a callback host code is waiting on, is let
		// run until it is past that.
		const auto start = std::chrono::steady_clock::now();
		const auto deadline = start + std::chrono::milliseconds(timeoutMs);
		const auto replaceDeadline = start + std::chrono::milliseconds(kReplaceCaptureWaitMs);
		std::string notReadyReason;
		std::string notReadyPosition;
		// how often each reason kept the world from being captured, for the log when it gives up
		std::map<std::string, uint32> notReadyCounts;
		uint32 attempts = 0;
		while (true)
		{
			attempts++;
			if (!ParkAllCores(coreCount, deadline))
			{
				// Abort rather than deadlock. A title spinning with interrupts disabled can
				// keep a core out of the scheduler indefinitely.
				ReleaseAndWaitForCores();
				s_scopeActive.store(false);
				m_status = QuiesceStatus::Timeout;
				return;
			}
			const bool ipcIdle = coreinit::IPCDriver_IsIdle();
			if (ipcIdle)
			{
				m_threadsRestartable = coreinit::__OSAreThreadsAtRestartableState(notReadyReason, notReadyPosition);
				if (m_threadsRestartable || (purpose == Purpose::Replace && std::chrono::steady_clock::now() >= replaceDeadline))
					break;
			}
			if (!ipcIdle)
			{
				notReadyReason = "IOSU requests pending: " + coreinit::IPCDriver_DescribeInFlight();
				notReadyPosition.clear();
			}
			notReadyCounts[notReadyReason]++;
			ReleaseAndWaitForCores();
			if (std::chrono::steady_clock::now() >= deadline)
			{
				cemuLog_log(LogType::Force, "Save state: the game did not reach a point a state can be taken from within {}ms ({} attempts): {} [{}]",
							timeoutMs, attempts, notReadyReason, notReadyPosition);
				for (const auto& [countedReason, count] : notReadyCounts)
					cemuLog_log(LogType::Force, "Save state:   {}x {}", count, countedReason);
				s_scopeActive.store(false);
				m_status = ipcIdle ? QuiesceStatus::ThreadsBusy : QuiesceStatus::IpcBusy;
				return;
			}
			std::this_thread::sleep_for(std::chrono::milliseconds(2));
		}

		// Cores are parked, so nothing new enters the ring from here on.
		DrainGpuRingBuffer(timeoutMs);

		// Only now can the GPU thread be parked: it is the thread that drains the ring, so
		// asking it to stop any earlier would prevent the drain from ever completing. A GPU
		// thread still running reads guest memory and owns caches derived from it, so without
		// it parked neither a capture nor a restore is safe.
		m_gpuParked = AcquireGpuThread(timeoutMs);
		if (!m_gpuParked)
		{
			ReleaseAndWaitForCores();
			s_scopeActive.store(false);
			m_status = QuiesceStatus::GpuBusy;
			return;
		}

		// 存档（和读档前的撤销点）要带上只在显卡上的贴图内容，趁显卡线程停在命令边界时读回
		if (!CaptureGpuTextures())
		{
			ReleaseGpuThread();
			ReleaseAndWaitForCores();
			s_scopeActive.store(false);
			m_status = QuiesceStatus::GpuBusy;
			return;
		}

		m_status = QuiesceStatus::Success;
		m_held = true;
	}

	bool QuiesceScope::CaptureGpuTextures()
	{
		s_gpuTextureCapturePending.store(true, std::memory_order_release);
		s_barrierCv.notify_all();
		std::unique_lock lock(s_barrierMutex);
		if (s_barrierCv.wait_for(lock, std::chrono::milliseconds(kGpuReleaseTimeoutMs),
								 [] { return !s_gpuTextureCapturePending.load(std::memory_order_acquire); }))
			return true;
		cemuLog_log(LogType::Force, "Save state: GPU thread did not read back its textures within {}ms", kGpuReleaseTimeoutMs);
		return false;
	}

	QuiesceScope::~QuiesceScope()
	{
		if (!m_held)
			return;
		// GPU first. Releasing it here means a pending cache drop has run to completion
		// before any guest code is allowed to submit a drawcall against the restored world.
		ReleaseGpuThread();
		ReleaseAndWaitForCores();
		s_scopeActive.store(false);
	}

	bool QuiesceScope::AcquireGpuThread(uint32 timeoutMs)
	{
		{
			std::unique_lock lock(s_barrierMutex);
			cemu_assert_debug(!s_gpuParked.load(std::memory_order_relaxed));
			s_gpuParkRequested.store(true, std::memory_order_relaxed);
		}
		s_barrierCv.notify_all();

		std::unique_lock lock(s_barrierMutex);
		const bool parked = s_barrierCv.wait_for(lock, std::chrono::milliseconds(timeoutMs),
												 [] { return s_gpuParked.load(std::memory_order_relaxed); });
		lock.unlock();
		if (!parked)
		{
			// A GPU blocked on work the parked cores were meant to provide will not reach
			// its safe point. Withdraw the request and carry on: the resulting state has a
			// drained ring but a live GPU thread, which is exactly what was captured before
			// the GPU joined the world-stop.
			s_gpuParkRequested.store(false, std::memory_order_relaxed);
			s_barrierCv.notify_all();
			cemuLog_log(LogType::Force, "Save state: GPU thread did not reach a safe point within {}ms", timeoutMs);
			return false;
		}
		return true;
	}

	void QuiesceScope::ReleaseGpuThread()
	{
		{
			std::unique_lock lock(s_barrierMutex);
			s_gpuParkRequested.store(false, std::memory_order_relaxed);
		}
		s_barrierCv.notify_all();

		if (!m_gpuParked)
		{
			// The GPU never parked, so nothing is going to clear the flag on the way out of
			// the barrier. Any pending drop still happens, just on the Latte thread's own
			// schedule the next time it goes idle.
			if (s_gpuCacheDropPending.load(std::memory_order_acquire))
				cemuLog_log(LogType::Force, "Save state: GPU cache drop deferred to the next idle point");
			return;
		}
		m_gpuParked = false;

		// The GPU clears s_gpuParked only after running any pending cache drop, so waiting
		// for it here is what orders the drop ahead of the PPC cores resuming.
		std::unique_lock lock(s_barrierMutex);
		if (!s_barrierCv.wait_for(lock, std::chrono::milliseconds(kGpuReleaseTimeoutMs),
								  [] { return !s_gpuParked.load(std::memory_order_relaxed); }))
		{
			cemuLog_log(LogType::Force, "Save state: GPU thread did not resume within {}ms", kGpuReleaseTimeoutMs);
		}
	}

	void QuiesceScope::ReleaseAndWaitForCores()
	{
		{
			std::unique_lock lock(s_barrierMutex);
			s_quiesceRequested.store(false, std::memory_order_relaxed);
		}
		s_barrierCv.notify_all();
		// Wait for every core to actually leave the barrier before undoing the run-queue
		// nudge, so the next quiesce starts from a known-zero park count.
		{
			std::unique_lock lock(s_barrierMutex);
			s_barrierCv.wait(lock, [] { return s_parkedCoreCount == 0; });
		}
		coreinit::__OSQuiesceReleaseCores();
	}
} // namespace SaveStates
