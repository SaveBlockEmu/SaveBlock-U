#include "input/AgentInput.h"
#include "JNIUtils.h"

// 命令通道（dev.dfd.fractal.agent）用的按帧输入。每一步的参数平铺在几个数组里：
// buttons 每步一个 VPAD 按键位；sticks 每步 4 个数（左 x、左 y、右 x、右 y），NaN 表示这一步不动这根摇杆；
// touches 每步 2 个数（x、y），NaN 表示这一步不按触屏；frames 每步的帧数。

extern "C" [[maybe_unused]] JNIEXPORT void JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeAgent_queueInput(JNIEnv* env, [[maybe_unused]] jclass clazz, jintArray buttons,
															  jfloatArray sticks, jfloatArray touches, jintArray frames)
{
	const jsize count = env->GetArrayLength(frames);
	cemu_assert(env->GetArrayLength(buttons) == count && env->GetArrayLength(sticks) == count * 4 && env->GetArrayLength(touches) == count * 2);
	std::vector<jint> buttonValues(count), frameValues(count);
	std::vector<jfloat> stickValues(count * 4), touchValues(count * 2);
	env->GetIntArrayRegion(buttons, 0, count, buttonValues.data());
	env->GetIntArrayRegion(frames, 0, count, frameValues.data());
	env->GetFloatArrayRegion(sticks, 0, count * 4, stickValues.data());
	env->GetFloatArrayRegion(touches, 0, count * 2, touchValues.data());

	std::vector<AgentInput::Step> steps(count);
	for (jsize i = 0; i < count; i++)
	{
		AgentInput::Step& step = steps[i];
		step.hold = (uint32)buttonValues[i];
		const jfloat* stick = &stickValues[i * 4];
		step.leftStick = !std::isnan(stick[0]);
		step.lx = stick[0];
		step.ly = stick[1];
		step.rightStick = !std::isnan(stick[2]);
		step.rx = stick[2];
		step.ry = stick[3];
		const jfloat* touch = &touchValues[i * 2];
		step.touch = !std::isnan(touch[0]);
		step.tx = touch[0];
		step.ty = touch[1];
		step.frames = (uint32)frameValues[i];
	}
	AgentInput::Queue(std::move(steps));
}

extern "C" [[maybe_unused]] JNIEXPORT jint JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeAgent_buttonBit(JNIEnv* env, [[maybe_unused]] jclass clazz, jstring name)
{
	return (jint)AgentInput::ButtonBit(JNIUtils::FromJString(env, name));
}

extern "C" [[maybe_unused]] JNIEXPORT jlong JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeAgent_pendingInputFrames([[maybe_unused]] JNIEnv* env, [[maybe_unused]] jclass clazz)
{
	return (jlong)AgentInput::PendingFrames();
}

extern "C" [[maybe_unused]] JNIEXPORT void JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeAgent_clearInput([[maybe_unused]] JNIEnv* env, [[maybe_unused]] jclass clazz)
{
	AgentInput::Clear();
}
