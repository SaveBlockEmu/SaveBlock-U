#include "util/helpers/PerformanceHint.h"
#include "Cafe/OS/libs/TCL/TCL.h"
#include "Cafe/HW/Latte/ISA/RegDefines.h"
#include "Cafe/OS/libs/gx2/GX2.h" // todo - remove dependency
#include "Cafe/HW/Latte/Core/Latte.h"
#include "Cafe/HW/Latte/Core/LattePerfLog.h"
#include "Cafe/SaveState/StateStream.h"
#include <unistd.h>
#include "Cafe/HW/Latte/Core/LatteDraw.h"
#include "Cafe/HW/Latte/Core/LatteShader.h"
#include "Cafe/HW/Latte/Core/LatteAsyncCommands.h"
#include "Cafe/GameProfile/GameProfile.h"
#include "Cafe/GraphicPack/GraphicPack2.h"
#include "WindowSystem.h"

#include "Cafe/HW/Latte/Core/LatteBufferCache.h"
#include "Cafe/HW/Latte/Core/LatteCachedFBO.h"

#include "Cafe/HW/Latte/Renderer/Renderer.h"
#include "Cafe/HW/Latte/Core/LatteIndices.h" // must follow Renderer.h (uses Renderer::INDEX_TYPE)
#include "Cafe/HW/Latte/Core/LatteTexture.h"
#include "Cafe/HW/Latte/Core/LatteTextureLoader.h"
#include "Cafe/HW/Latte/Core/LatteTextureReadbackInfo.h"
#include "Cafe/HW/Latte/Core/LattePerfLog.h"
#include "Cafe/SaveState/StateFile.h"
#include "util/helpers/helpers.h"

#include <imgui.h>
#include "config/ActiveSettings.h"

#include "Cafe/CafeSystem.h"

LatteGPUState_t LatteGPUState = {};

// 存档：显卡画出来的贴图内容。
//
// 游戏用显卡画进贴图的东西（渲染目标，以及每帧读上一帧结果的反馈贴图）只在显卡上，模拟器不会把它们
// 写回游戏内存。读档时贴图缓存整个清空，再从恢复后的游戏内存重新载入，这些内容就丢了：Nintendo Land
// 读档后 3D 场景一直是黑的。所以存档时把被显卡改写过的颜色贴图读回来、写进存档；读档清空缓存后，
// 按原来的参数重建这些贴图，把数据传回显卡。
struct SavedGpuTextureLevel
{
	uint32 slice;
	uint32 mip;
	uint32 width;
	uint32 height;
	std::vector<uint8> data; // 显卡上的格式，逐行紧挨着
};

struct SavedGpuTexture
{
	uint32 dim;
	uint32 physAddress;
	uint32 physMipAddress;
	uint32 format;
	uint32 tileMode;
	uint32 width;
	uint32 height;
	uint32 depth;
	uint32 pitch;
	uint32 mipLevels;
	uint32 swizzle;
	std::vector<SavedGpuTextureLevel> levels;
};

// 世界停住时显卡线程读回的贴图，供存档和读档前的撤销点写进去
static std::vector<SavedGpuTexture> s_capturedGpuTextures;
// 读档读进来的贴图，等显卡线程清空缓存后放回去
static std::vector<SavedGpuTexture> s_gpuTexturesToRestore;

// 读回用的是 Vulkan 后端 32 MB 的环形缓冲区（TEXTURE_READBACK_SIZE），单层不能超过它
static constexpr uint32 kMaxSavedGpuTextureLevelBytes = 24 * 1024 * 1024;

// 能原样读回、再原样传回的贴图：颜色贴图，包括 3D 贴图（游戏常用显卡画的 3D 贴图做调色表，丢了整个画面就是黑的）。
// 深度贴图、多重采样和被图形包改了分辨率的贴图读不回或者传不回去，跳过
static bool LatteSavedTexture_IsSupported(LatteTexture* tex)
{
	if (tex->isDepth || tex->overwriteInfo.hasResolutionOverwrite)
		return false;
	switch (tex->dim)
	{
	case Latte::E_DIM::DIM_1D:
	case Latte::E_DIM::DIM_2D:
	case Latte::E_DIM::DIM_2D_ARRAY:
	case Latte::E_DIM::DIM_CUBEMAP:
	case Latte::E_DIM::DIM_3D:
		return true;
	default:
		return false;
	}
}

// 显卡上一个像素占几个字节；压缩格式返回 0
static uint32 LatteSavedTexture_HostBytesPerTexel(LatteTexture* tex)
{
	TextureDecoder* decoder = g_renderer->texture_chooseDecodedFormat(tex->format, tex->isDepth, tex->dim, tex->width, tex->height);
	if (!decoder || Latte::IsCompressedFormat(tex->format))
		return 0;
	LatteTextureLoaderCtx ctx{};
	ctx.width = tex->width;
	ctx.height = tex->height;
	return (uint32)decoder->getBytesPerTexel(&ctx);
}

// 读回一层；读不回（格式不支持、大小对不上）时返回原因，读回了返回空字符串
static std::string LatteSavedTexture_ReadLevel(LatteTexture* tex, uint32 hostBytesPerTexel, sint32 mip, sint32 slice, SavedGpuTextureLevel& level)
{
	level.slice = (uint32)slice;
	level.mip = (uint32)mip;
	level.width = (uint32)tex->GetMipWidth(mip);
	level.height = (uint32)tex->GetMipHeight(mip);
	const size_t rowBytes = (size_t)level.width * hostBytesPerTexel;
	const size_t levelBytes = rowBytes * level.height;
	if (levelBytes > kMaxSavedGpuTextureLevelBytes)
		return fmt::format("mip {} slice {} is {} bytes, more than the readback buffer takes", mip, slice, levelBytes);
	// 一层一张视图：数组和立方体贴图的一层按 2D 看，1D 贴图只能按 1D 看。
	// 3D 贴图的视图只能包含整个深度，读哪一片由 m_firstSlice 指定（见 LatteTextureReadbackInfoVk::StartTransfer）
	LatteTextureView* view;
	if (tex->Is3DTexture())
		view = tex->GetOrCreateView(Latte::E_DIM::DIM_3D, tex->format, mip, 1, 0, tex->depth);
	else
		view = tex->GetOrCreateView(tex->dim == Latte::E_DIM::DIM_1D ? Latte::E_DIM::DIM_1D : Latte::E_DIM::DIM_2D, tex->format, mip, 1, slice, 1);
	LatteTextureReadbackInfo* info = g_renderer->texture_createReadback(view);
	if (!info)
		return fmt::format("mip {} slice {}: the renderer cannot read this format back", mip, slice);
	info->m_firstSlice = slice;
	// 读回的每行字节数等于显卡上的一行，数据才能原样传回去
	if (info->m_rowPitch != rowBytes)
	{
		const uint32 readbackRowPitch = info->m_rowPitch;
		delete info;
		return fmt::format("mip {} slice {}: readback rows are {} bytes, host rows {}", mip, slice, readbackRowPitch, rowBytes);
	}
	info->StartTransfer();
	info->ForceFinish();
	level.data.assign(info->GetData(), info->GetData() + levelBytes);
	info->ReleaseData();
	delete info;
	return {};
}

static std::string LatteSavedTexture_Describe(LatteTexture* tex)
{
	return fmt::format("{:08x} mip {:08x} {}x{}x{} fmt {:04x} dim {} tile {} pitch {} mips {} depth {}", tex->physAddress, tex->physMipAddress,
					   tex->width, tex->height, tex->depth, (uint32)tex->format, (uint32)tex->dim, (uint32)tex->tileMode, tex->pitch,
					   tex->mipLevels, tex->isDepth);
}

// 世界停住、显卡线程停在命令边界时调用（见 SaveStates::GpuHandleStateWork）
void Latte_CaptureGpuTexturesForState()
{
	// 还没做完的读回先做完：它们用同一个缓冲区，读回的内容也应该在游戏内存被存下之前写进去
	LatteTextureReadback_UpdateFinishedTransfers(true);

	// perf/tuning.txt log_state_textures=1：把读回的每张贴图也写进日志，跳过的贴图总是写
	static const bool s_logCaptured = PerfLog::Tunable("log_state_textures", 0) != 0;
	s_capturedGpuTextures.clear();
	size_t totalBytes = 0;
	uint32 skipped = 0;
	for (LatteTexture* tex : LatteTexture::GetAllTextures())
	{
		if (!tex || tex->isHostOnlyCopy || !tex->isUpdatedOnGPU)
			continue;
		const uint32 hostBytesPerTexel = LatteSavedTexture_IsSupported(tex) ? LatteSavedTexture_HostBytesPerTexel(tex) : 0;
		if (hostBytesPerTexel == 0)
		{
			cemuLog_log(LogType::Force, "Save state: skip GPU-written texture {}: depth, multisampled, resized by a graphic pack or compressed",
						LatteSavedTexture_Describe(tex));
			skipped++;
			continue;
		}
		SavedGpuTexture saved{};
		saved.dim = (uint32)tex->dim;
		saved.physAddress = tex->physAddress;
		saved.physMipAddress = tex->physMipAddress;
		saved.format = (uint32)tex->format;
		saved.tileMode = (uint32)tex->tileMode;
		saved.width = (uint32)tex->width;
		saved.height = (uint32)tex->height;
		saved.depth = (uint32)tex->depth;
		saved.pitch = (uint32)tex->pitch;
		saved.mipLevels = (uint32)tex->mipLevels;
		saved.swizzle = tex->swizzle;
		std::string failure;
		for (sint32 mip = 0; mip < tex->mipLevels && failure.empty(); mip++)
		{
			// 3D 贴图每降一级 mip，深度也减半；数组和立方体贴图每级的层数不变
			for (sint32 slice = 0; slice < tex->GetMipDepth(mip) && failure.empty(); slice++)
			{
				SavedGpuTextureLevel& level = saved.levels.emplace_back();
				failure = LatteSavedTexture_ReadLevel(tex, hostBytesPerTexel, mip, slice, level);
				totalBytes += level.data.size();
			}
		}
		if (!failure.empty())
		{
			cemuLog_log(LogType::Force, "Save state: skip GPU-written texture {}: {}", LatteSavedTexture_Describe(tex), failure);
			skipped++;
			continue;
		}
		if (s_logCaptured)
			cemuLog_log(LogType::Force, "Save state: read back texture {}", LatteSavedTexture_Describe(tex));
		s_capturedGpuTextures.emplace_back(std::move(saved));
	}
	cemuLog_log(LogType::Force, "Save state: read back {} GPU-written textures ({} KiB), skipped {}",
				s_capturedGpuTextures.size(), totalBytes / 1024, skipped);
}

// 世界恢复运行时调用：读回的贴图已经写进存档或撤销点，不再需要
void Latte_DiscardCapturedGpuTextures()
{
	s_capturedGpuTextures.clear();
	s_capturedGpuTextures.shrink_to_fit();
}

static void LatteSavedTexture_DoState(SaveStates::StateStream& s, SavedGpuTexture& tex)
{
	s.Do(tex.dim);
	s.Do(tex.physAddress);
	s.Do(tex.physMipAddress);
	s.Do(tex.format);
	s.Do(tex.tileMode);
	s.Do(tex.width);
	s.Do(tex.height);
	s.Do(tex.depth);
	s.Do(tex.pitch);
	s.Do(tex.mipLevels);
	s.Do(tex.swizzle);
	uint32 levelCount = (uint32)tex.levels.size();
	s.Do(levelCount);
	if (s.IsReading())
		tex.levels.resize(levelCount);
	for (SavedGpuTextureLevel& level : tex.levels)
	{
		s.Do(level.slice);
		s.Do(level.mip);
		s.Do(level.width);
		s.Do(level.height);
		s.DoPODVector(level.data);
	}
}

// 在清空后的缓存里按原来的参数重建贴图，把读回的内容传回显卡
static void LatteSavedTexture_RestoreAll()
{
	uint32 restored = 0;
	for (SavedGpuTexture& saved : s_gpuTexturesToRestore)
	{
		LatteTextureView* view = LatteTexture_CreateTexture((Latte::E_DIM)saved.dim, saved.physAddress, saved.physMipAddress,
															 (Latte::E_GX2SURFFMT)saved.format, saved.width, saved.height, saved.depth,
															 saved.pitch, saved.mipLevels, saved.swizzle, (Latte::E_HWTILEMODE)saved.tileMode, false);
		LatteTexture* tex = view->baseTexture;
		// 这个版本的图形包改了它的分辨率：存下的数据放不进去，留给游戏重新画
		if (tex->overwriteInfo.hasResolutionOverwrite)
			continue;
		for (SavedGpuTextureLevel& level : saved.levels)
			g_renderer->texture_loadSlice(tex, (sint32)level.width, (sint32)level.height, 1, level.data.data(),
										  (sint32)level.slice, (sint32)level.mip, (uint32)level.data.size());
		// 当作显卡刚画过：游戏内存里没有这些内容，不能拿内存去比对、覆盖它
		tex->isDataDefined = true;
		tex->lastWriteEventCounter = LatteTexture_getNextUpdateEventCounter();
		LatteTC_FlagSliceAsGPUUpdated(tex, 0, 0);
		LatteTC_ResetTextureChangeTracker(tex, true);
		if (PerfLog::Tunable("log_state_textures", 0) != 0)
			cemuLog_log(LogType::Force, "Save state: restored texture {}", LatteSavedTexture_Describe(tex));
		restored++;
	}
	cemuLog_log(LogType::Force, "Save state: restored {} of {} GPU-written textures", restored, s_gpuTexturesToRestore.size());
	s_gpuTexturesToRestore.clear();
	s_gpuTexturesToRestore.shrink_to_fit();
}

// Save states: Latte GPU state that lives on the host side.
//
// The flip handshake is split across the host/guest boundary. The guest's request and
// execute counters live in the GX2 shared area (guest memory, restored by MEMR), but the
// count of swaps the GPU has actually seen is a host atomic:
//
//     LatteCommandProcessor.cpp: LatteGPUState.flipRequestCount.fetch_add(1)  (GPU side)
//     LatteTiming.cpp:           if (flipRequestCount > 0) { fetch_sub(1); guest execute++ }
//
// A state load rewinds the guest counters and empties the command ring, discarding any
// swap command that was still in flight. If the host counter is not restored alongside
// them, a guest that comes back with a pending flip waits for a swap that can never be
// executed: the game keeps running but the picture never updates again.
void Latte_DoState(SaveStates::StateStream& s, uint32 formatVersion)
{
	s.DoMarker(SaveStates::kMarkerLATT, "Latte/gpu-state");

	uint64 flipRequestCount = LatteGPUState.flipRequestCount.load();
	s.Do(flipRequestCount);
	if (s.IsReading())
		LatteGPUState.flipRequestCount.store(flipRequestCount);

	// Frame/flip counters are only used for statistics and pacing heuristics, but keeping
	// them consistent with the restored world costs nothing.
	s.Do(LatteGPUState.frameCounter);
	s.Do(LatteGPUState.flipCounter);

	// 显卡画出来的贴图（见 Latte_CaptureGpuTexturesForState）。格式 5 的存档没有这一段
	if (formatVersion >= SaveStates::kStateFormatGpuTextures)
	{
		std::vector<SavedGpuTexture>& textures = s.IsReading() ? s_gpuTexturesToRestore : s_capturedGpuTextures;
		uint32 count = (uint32)textures.size();
		s.Do(count);
		if (s.IsReading())
			textures.resize(count);
		for (SavedGpuTexture& tex : textures)
			LatteSavedTexture_DoState(s, tex);
	}
	else if (s.IsReading())
		s_gpuTexturesToRestore.clear();

	s.DoMarker(SaveStates::kMarkerLATT, "Latte/gpu-state-end");
}

// Save states: drop the host GPU caches that a state load invalidates.
//
// The texture cache, the buffer cache and the index cache are all keyed by *guest address*.
// That key is only meaningful while the contents of those addresses evolve the way the GPU
// observed them evolving. A state load replaces every one of those addresses at once, with
// data from a different point in time, so every cached entry becomes a host-side copy of
// something that was never there -- and the caches cannot notice, because their
// invalidation is driven by guest writes they did not see happen.
//
// Compiled shaders and pipelines are deliberately kept. They are keyed by the hash of the
// shader program rather than by an address, so a state load cannot invalidate them, and
// rebuilding them is precisely what makes a cold boot stutter.
//
// Called only from the Latte thread (see SaveStates::GpuHandleStateWork), at a command
// packet boundary, with guest memory already restored.
void Latte_DropCachesForStateLoad()
{
	// Detach the current render targets before deleting anything. Deleting a texture tears
	// down the cached FBOs that reference it, and leaving a binding that points at a view
	// about to be freed is how a cache drop turns into a use-after-free on the next draw.
	for (uint32 i = 0; i < Latte::GPU_LIMITS::NUM_COLOR_ATTACHMENTS; i++)
		LatteMRT::SetColorAttachment(i, nullptr);
	LatteMRT::SetDepthAndStencilAttachment(nullptr, false);

	LatteTC_UnloadAllTextures();  // also drops every cached FBO and the empty FBO
	LatteBufferCache_UnloadAll(); // vertex/uniform/attribute data staged out of guest RAM
	LatteIndices_invalidateAll(); // converted index buffers, keyed by guest address

	// 显卡画出来、游戏内存里没有的贴图内容，从存档里放回去
	LatteSavedTexture_RestoreAll();

	// Make the next drawcall re-resolve its textures and render targets from the restored
	// guest registers instead of trusting anything carried over from before the load.
	LatteGPUState.repeatTextureInitialization = true;
	LatteGPUState.activeShaderHasError = false;

	cemuLog_log(LogType::Force, "Save state: GPU caches dropped");
}

std::atomic_bool sLatteThreadRunning = false;
std::atomic_bool sLatteThreadFinishedInit = false;

void LatteThread_Exit();

void Latte_LoadInitialRegisters()
{
	LatteGPUState.contextNew.CB_TARGET_MASK.set_MASK(0xFFFFFFFF);
	LatteGPUState.contextNew.VGT_MULTI_PRIM_IB_RESET_INDX.set_RESTART_INDEX(0xFFFFFFFF);
	LatteGPUState.contextNew.VGT_DMA_NUM_INSTANCES.set_NUM_INSTANCES(1);
	LatteGPUState.contextRegister[Latte::REGADDR::PA_CL_CLIP_CNTL] = 0;
	*(float*)&LatteGPUState.contextRegister[mmDB_DEPTH_CLEAR] = 1.0f;
}

extern bool gx2WriteGatherInited;

LatteTextureView* osScreenTVTex[2] = { nullptr };
LatteTextureView* osScreenDRCTex[2] = { nullptr };

LatteTextureView* LatteHandleOSScreen_getOrCreateScreenTex(MPTR physAddress, uint32 width, uint32 height, uint32 pitch)
{
	LatteTextureView* texView = LatteTextureViewLookupCache::lookup(physAddress, width, height, 1, pitch, 0, 1, 0, 1, Latte::E_GX2SURFFMT::R8_G8_B8_A8_UNORM, Latte::E_DIM::DIM_2D);
	if (texView)
		return texView;
	return LatteTexture_CreateTexture(Latte::E_DIM::DIM_2D, physAddress, 0, Latte::E_GX2SURFFMT::R8_G8_B8_A8_UNORM, width, height, 1, pitch, 1, 0, Latte::E_HWTILEMODE::TM_LINEAR_ALIGNED, false);
}

void LatteHandleOSScreen_prepareTextures()
{
	osScreenTVTex[0] = LatteHandleOSScreen_getOrCreateScreenTex(LatteGPUState.osScreen.screen[0].physPtr, 1280, 720, 1280);
	osScreenTVTex[1] = LatteHandleOSScreen_getOrCreateScreenTex(LatteGPUState.osScreen.screen[0].physPtr + 1280 * 720 * 4, 1280, 720, 1280);
	osScreenDRCTex[0] = LatteHandleOSScreen_getOrCreateScreenTex(LatteGPUState.osScreen.screen[1].physPtr, 854, 480, 0x380);
	osScreenDRCTex[1] = LatteHandleOSScreen_getOrCreateScreenTex(LatteGPUState.osScreen.screen[1].physPtr + 896 * 480 * 4, 854, 480, 0x380);
}

void LatteRenderTarget_copyToBackbuffer(LatteTextureView* textureView, bool isPadView);

bool LatteHandleOSScreen_TV()
{
	if (!LatteGPUState.osScreen.screen[0].isEnabled)
		return false;
	if (LatteGPUState.osScreen.screen[0].flipExecuteCount == LatteGPUState.osScreen.screen[0].flipRequestCount)
		return false;
	LatteHandleOSScreen_prepareTextures();

	sint32 bufferDisplayTV = (LatteGPUState.osScreen.screen[0].flipRequestCount & 1) ^ 1;
	sint32 bufferDisplayDRC = (LatteGPUState.osScreen.screen[1].flipRequestCount & 1) ^ 1;

	const uint32 bufferIndexTV = (bufferDisplayTV);
	const uint32 bufferIndexDRC = bufferDisplayDRC;

	LatteTexture_ReloadData(osScreenTVTex[bufferIndexTV]->baseTexture);

	// TV screen
	LatteRenderTarget_copyToBackbuffer(osScreenTVTex[bufferIndexTV]->baseTexture->baseView, false);
	
	if (LatteGPUState.osScreen.screen[0].flipExecuteCount != LatteGPUState.osScreen.screen[0].flipRequestCount)
		LatteGPUState.osScreen.screen[0].flipExecuteCount.store(LatteGPUState.osScreen.screen[0].flipRequestCount);
	return true;
}

bool LatteHandleOSScreen_DRC()
{
	if (!LatteGPUState.osScreen.screen[1].isEnabled)
		return false;
	if (LatteGPUState.osScreen.screen[1].flipExecuteCount == LatteGPUState.osScreen.screen[1].flipRequestCount)
		return false;
	LatteHandleOSScreen_prepareTextures();

	sint32 bufferDisplayDRC = (LatteGPUState.osScreen.screen[1].flipRequestCount & 1) ^ 1;

	const uint32 bufferIndexDRC = bufferDisplayDRC;

	LatteTexture_ReloadData(osScreenDRCTex[bufferIndexDRC]->baseTexture);

	// GamePad screen
	LatteRenderTarget_copyToBackbuffer(osScreenDRCTex[bufferIndexDRC]->baseTexture->baseView, true);

	if (LatteGPUState.osScreen.screen[1].flipExecuteCount != LatteGPUState.osScreen.screen[1].flipRequestCount)
		LatteGPUState.osScreen.screen[1].flipExecuteCount.store(LatteGPUState.osScreen.screen[1].flipRequestCount);
	return true;
}

void LatteThread_HandleOSScreen()
{
	bool swapTV = LatteHandleOSScreen_TV();
	bool swapDRC = LatteHandleOSScreen_DRC();
	if(swapTV || swapDRC)
		g_renderer->SwapBuffers(swapTV, swapDRC);
}

int Latte_ThreadEntry()
{
	SetThreadName("LatteThread");
	PerfLog::MarkRenderThread();
	// fast_cores bit 1: keep the GPU command thread off the slowest CPU cluster
	if (PerfLog::Tunable("fast_cores", 0) & 2)
		cemuLog_log(LogType::Force, "LatteThread: pinned to {} fast CPUs", PinCurrentThreadToFastCores());
	// off the little cluster by default like the PPC core threads (big_cores=0 turns it off)
	{
		uint64 mask = (uint64)PerfLog::Tunable("cpu_mask_latte", 0);
		if (mask == 0 && PerfLog::Tunable("big_cores", 1) != 0)
			mask = GetBigCoreMask();
		if (mask && PinCurrentThreadToCpuMask(mask))
			cemuLog_log(LogType::Force, "LatteThread: pinned to CPU mask {:#x}", mask);
	}
	PerfHint::RegisterCurrentThread(PerfHint::Role::Gpu);
	sint32 w,h;
	WindowSystem::GetWindowPhysSize(w,h);

	// renderer
	g_renderer->Initialize();
	RendererOutputShader::InitializeStatic();

	LatteTiming_Init();
	LatteTexture_init();
	LatteTC_Init();
	// GPU buffer cache heap: Cemu's 164 MB, 256 MB on phones with 6 GB of RAM or more. Cars 3 on the Retroid Pocket 5 (8 GB)
	// sometimes couldn't fit a 34 MB streamout range in 164 MB ("Failed to free enough memory in GPU buffer", 4 of 14 runs on
	// 18/11, system driver and Turnip); with 256 MB 0 of 4. buffer_cache_mb in perf/tuning.txt overrides it
	{
		const uint64 ramBytes = (uint64)sysconf(_SC_PHYS_PAGES) * (uint64)sysconf(_SC_PAGE_SIZE);
		const sint64 defaultMB = ramBytes >= 5120ull * 1024 * 1024 ? 256 : 164; // "6 GB" phones report ~5.5 GB, "4 GB" ~3.6
		const sint64 bufferCacheMB = std::clamp<sint64>(PerfLog::Tunable("buffer_cache_mb", defaultMB), 64, 1024);
		cemuLog_log(LogType::Force, "GPU buffer cache: {} MB ({} MB of RAM)", bufferCacheMB, ramBytes >> 20);
		LatteBufferCache_init((size_t)bufferCacheMB * 1024 * 1024);
	}
	LatteQuery_Init();
	LatteSHRC_Init();
	LatteStreamout_InitCache();

	g_renderer->renderTarget_setViewport(0, 0, w, h, 0.0f, 1.0f);
	
	// enable GLSL gl_PointSize support
	// glEnable(GL_PROGRAM_POINT_SIZE); // breaks shader caching on AMD (as of 2018)
	
	LatteGPUState.glVendor = GLVENDOR_UNKNOWN;
	switch(g_renderer->GetVendor())
	{
	case GfxVendor::AMD: 
		LatteGPUState.glVendor = GLVENDOR_AMD;
		break;
	case GfxVendor::Intel:
		LatteGPUState.glVendor = GLVENDOR_INTEL; 
		break;
	case GfxVendor::Nvidia: 
		LatteGPUState.glVendor = GLVENDOR_NVIDIA; 
		break;
	case GfxVendor::Apple:
		LatteGPUState.glVendor = GLVENDOR_APPLE;
	default:
		break;
	}

	sLatteThreadFinishedInit = true;

	// register debug handler
	if (cemuLog_isLoggingEnabled(LogType::OpenGLLogging))
		g_renderer->EnableDebugMode();

	// wait till a game is started
	while( true )
	{
		if( CafeSystem::IsTitleRunning() )
			break;

		g_renderer->DrawEmptyFrame(true);
		g_renderer->DrawEmptyFrame(false);
		g_renderer->CancelScreenshotRequest(); // keep the screenshot request queue empty
		std::this_thread::sleep_for(std::chrono::milliseconds(1000/60));
	}

	g_renderer->DrawEmptyFrame(true);

	// before doing anything with game specific shaders, we need to wait for graphic packs to finish loading
	GraphicPack2::WaitUntilReady();
	// if legacy packs are enabled we cannot use the colorbuffer resolution optimization
	LatteGPUState.allowFramebufferSizeOptimization = true;
	for(auto& pack : GraphicPack2::GetActiveGraphicPacks())
	{
		if(pack->AllowRendertargetSizeOptimization())
			continue;
		for(auto& rule : pack->GetTextureRules())
		{
			if(rule.filter_settings.width >= 0 || rule.filter_settings.height >= 0 || rule.filter_settings.depth >= 0 ||
				rule.overwrite_settings.width >= 0 || rule.overwrite_settings.height >= 0 || rule.overwrite_settings.depth >= 0)
			{
				LatteGPUState.allowFramebufferSizeOptimization = false;
				cemuLog_log(LogType::Force, "Graphic pack \"{}\" prevents rendertarget size optimization. This warning can be ignored and is intended for graphic pack developers", pack->GetName());
				break;
			}
		}
	}
	// load disk shader cache
    LatteShaderCache_Load();
	// init registers
	Latte_LoadInitialRegisters();
	// let CPU thread know the GPU is done initializing
	g_isGPUInitFinished = true;
	// wait until CPU has called GX2Init()
	while (LatteGPUState.gx2InitCalled == 0)
	{
		std::this_thread::yield();
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
		LatteThread_HandleOSScreen();
		if (Latte_GetStopSignal())
			LatteThread_Exit();
	}
	LatteCP_ProcessRingbuffer();
	cemu_assert_debug(false); // should never reach
	return 0;
}

std::thread sLatteThread;
std::mutex sLatteThreadStateMutex;

// initializes GPU thread which in turn also activates graphic packs
// does not return until the thread finished initialization
void Latte_Start()
{
	std::unique_lock _lock(sLatteThreadStateMutex);
	cemu_assert_debug(!sLatteThreadRunning);
	sLatteThreadRunning = true;
	sLatteThreadFinishedInit = false;
	sLatteThread = std::thread(Latte_ThreadEntry);
	// wait until initialized
	while (!sLatteThreadFinishedInit)
	{
		std::this_thread::sleep_for(std::chrono::milliseconds(1));
	}
}

void Latte_Stop()
{
	std::unique_lock _lock(sLatteThreadStateMutex);
	if (!sLatteThreadRunning)
		return;
	sLatteThreadRunning = false;
	_lock.unlock();
	TCL::TCLGPUWake(); // in case the GPU thread sleeps waiting for commands
	sLatteThread.join();
}

bool Latte_GetStopSignal()
{
	return !sLatteThreadRunning;
}

void LatteThread_Exit()
{
	if (g_renderer)
		g_renderer->Shutdown();
    // clean up vertex/uniform cache
    LatteBufferCache_UnloadAll();
	// clean up texture cache
	LatteTC_UnloadAllTextures();
	// clean up runtime shader cache
    LatteSHRC_UnloadAll();
    // close disk cache
    LatteShaderCache_Close();
	RendererOutputShader::ShutdownStatic();
    // destroy renderer but make sure that g_renderer remains valid until the destructor has finished
	if (g_renderer)
	{
		Renderer* renderer = g_renderer.get();
		delete renderer;
		g_renderer.release();
	}
	// reset GPU7 state
	std::memset(&LatteGPUState, 0, sizeof(LatteGPUState));
	pthread_exit(nullptr);
	cemu_assert_unimplemented();
}
