#include "input/AgentInput.h"

#include <deque>
#include <mutex>

namespace AgentInput
{
	namespace
	{
		// 队列由命令通道的线程写入，由读 GamePad 的模拟 CPU 线程取出
		std::mutex s_mutex;
		std::deque<Step> s_steps;
		uint32 s_doneInFront = 0; // 队首步骤已经执行的帧数
	} // namespace

	uint32 ButtonBit(std::string_view name)
	{
		// 和 VPADController.cpp 里的 VPAD 按键位相同
		static constexpr std::pair<std::string_view, uint32> kButtons[] = {
			{"A", 0x8000}, {"B", 0x4000}, {"X", 0x2000}, {"Y", 0x1000},
			{"L", 0x0020}, {"R", 0x0010}, {"ZL", 0x0080}, {"ZR", 0x0040},
			{"PLUS", 0x0008}, {"MINUS", 0x0004},
			{"UP", 0x0200}, {"DOWN", 0x0100}, {"LEFT", 0x0800}, {"RIGHT", 0x0400},
		};
		for (const auto& [buttonName, bit] : kButtons)
		{
			if (buttonName == name)
				return bit;
		}
		return 0;
	}

	void Queue(std::vector<Step> steps)
	{
		std::scoped_lock lock(s_mutex);
		for (Step& step : steps)
		{
			cemu_assert(step.frames > 0);
			s_steps.push_back(step);
		}
	}

	uint64 PendingFrames()
	{
		std::scoped_lock lock(s_mutex);
		uint64 frames = 0;
		for (const Step& step : s_steps)
			frames += step.frames;
		return frames - s_doneInFront;
	}

	void Clear()
	{
		std::scoped_lock lock(s_mutex);
		s_steps.clear();
		s_doneInFront = 0;
	}

	bool NextFrame(Step& out)
	{
		std::scoped_lock lock(s_mutex);
		if (s_steps.empty())
			return false;
		out = s_steps.front();
		if (++s_doneInFront == out.frames)
		{
			s_steps.pop_front();
			s_doneInFront = 0;
		}
		return true;
	}
} // namespace AgentInput
