#include "Cafe/SaveState/SaveState.h"
#include "Cafe/SaveState/CallableSymbols.h"
#include "Cafe/CafeSystem.h"
#include "JNIUtils.h"

// Every call blocks until the emulator has finished, so they run off the main thread. The world stop
// they use must not be requested from an emulated core, which the app's own threads never are.

namespace
{
	// null on success, the reason otherwise
	jstring ResultToJString(JNIEnv* env, const SaveStates::OperationResult& result)
	{
		if (result.success)
			return nullptr;
		return JNIUtils::ToJString(env, result.message);
	}

	fs::path SlotPath(jint slot)
	{
		if (slot < 0 || !CafeSystem::IsTitleRunning())
			return {};
		return SaveStates::GetSlotPath((uint32)slot);
	}
} // namespace

extern "C" [[maybe_unused]] JNIEXPORT jint JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_getSlotCount([[maybe_unused]] JNIEnv* env, [[maybe_unused]] jclass clazz)
{
	return (jint)SaveStates::kSlotCount;
}

extern "C" [[maybe_unused]] JNIEXPORT jstring JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_saveState(JNIEnv* env, [[maybe_unused]] jclass clazz, jint slot)
{
	const fs::path path = SlotPath(slot);
	if (path.empty())
		return JNIUtils::ToJString(env, std::string_view("No game is running"));
	return ResultToJString(env, SaveStates::SaveToFile(path));
}

extern "C" [[maybe_unused]] JNIEXPORT jstring JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_loadState(JNIEnv* env, [[maybe_unused]] jclass clazz, jint slot)
{
	const fs::path path = SlotPath(slot);
	if (path.empty())
		return JNIUtils::ToJString(env, std::string_view("No game is running"));
	return ResultToJString(env, SaveStates::LoadFromFile(path));
}

extern "C" [[maybe_unused]] JNIEXPORT jstring JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_undoLoadState(JNIEnv* env, [[maybe_unused]] jclass clazz)
{
	if (!CafeSystem::IsTitleRunning())
		return JNIUtils::ToJString(env, std::string_view("No game is running"));
	return ResultToJString(env, SaveStates::UndoLoadState());
}

extern "C" [[maybe_unused]] JNIEXPORT jboolean JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_hasUndoState([[maybe_unused]] JNIEnv* env, [[maybe_unused]] jclass clazz)
{
	return SaveStates::HasUndoState();
}

extern "C" [[maybe_unused]] JNIEXPORT jboolean JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_isTitleRunning([[maybe_unused]] JNIEnv* env, [[maybe_unused]] jclass clazz)
{
	return SaveStates::IsTitleRunning();
}

// path of the state file of a slot of the running game, empty when no game runs
extern "C" [[maybe_unused]] JNIEXPORT jstring JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_getSlotPath(JNIEnv* env, [[maybe_unused]] jclass clazz, jint slot)
{
	return JNIUtils::ToJString(env, _pathToUtf8(SlotPath(slot)));
}

// seconds since 1970 the state in a slot was taken, -1 when the slot is empty, 0 when it cannot be read
extern "C" [[maybe_unused]] JNIEXPORT jlong JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_getSlotTimestamp([[maybe_unused]] JNIEnv* env, [[maybe_unused]] jclass clazz, jint slot)
{
	if (SlotPath(slot).empty())
		return -1;
	const SaveStates::SlotInfo info = SaveStates::QuerySlot((uint32)slot);
	if (!info.exists)
		return -1;
	return (jlong)info.head.unixTimestamp;
}

// why a slot's state cannot be loaded into the running game; empty when it can (or the slot is empty)
extern "C" [[maybe_unused]] JNIEXPORT jstring JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_getSlotIncompatibility(JNIEnv* env, [[maybe_unused]] jclass clazz, jint slot)
{
	if (SlotPath(slot).empty())
		return JNIUtils::ToJString(env, std::string_view(""));
	return JNIUtils::ToJString(env, SaveStates::QuerySlot((uint32)slot).incompatibility);
}

// 存档用的模拟器函数符号表（Cafe/SaveState/CallableSymbols.h），应用启动时交一次
extern "C" [[maybe_unused]] JNIEXPORT void JNICALL
Java_dev_dfd_fractal_nativeinterface_NativeSaveStates_loadCallableSymbols(JNIEnv* env, [[maybe_unused]] jclass clazz, jstring table)
{
	CallableSymbols::Load(JNIUtils::FromJString(env, table));
}
