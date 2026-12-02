#pragma once

// SaveBlock 命令通道的按帧输入（见 docs/saveblock/AGENT_CONTROL.md 的 input 命令）。
// agent 排进队列一串步骤，每一步按住一组输入若干帧；“一帧”是游戏读一次 GamePad（VPADRead），
// 所以同一串步骤在快慢不同的设备上效果一样。输入叠加在屏幕按键和实体手柄的输入上。
namespace AgentInput
{
	struct Step
	{
		uint32 hold = 0; // VPAD 按键位，见 ButtonBit
		bool leftStick = false; // 为 true 时左摇杆放在 (lx, ly)，-1 到 1
		float lx = 0.0f, ly = 0.0f;
		bool rightStick = false;
		float rx = 0.0f, ry = 0.0f;
		bool touch = false; // 为 true 时按住 GamePad 触屏上的 (tx, ty)，0 到 1，从左上角算
		float tx = 0.0f, ty = 0.0f;
		uint32 frames = 0;
	};

	// 按键名对应的 VPAD 按键位：A B X Y L R ZL ZR PLUS MINUS UP DOWN LEFT RIGHT；不认识的名字返回 0
	uint32 ButtonBit(std::string_view name);

	// 把步骤排到队列末尾
	void Queue(std::vector<Step> steps);
	// 队列里还没执行的帧数
	uint64 PendingFrames();
	void Clear();

	// 游戏每读一次 GamePad 调用一次：取出这一帧的输入，并前进一帧。队列空时返回 false
	bool NextFrame(Step& out);
} // namespace AgentInput
