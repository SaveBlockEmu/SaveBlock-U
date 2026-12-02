#pragma once

#include "Cafe/SaveState/StateStream.h"

namespace SaveStates
{
	// On-disk container:
	//
	//   [StateFileHeader]  fixed size, never compressed
	//   [HEAD payload]     fingerprint + metadata, deliberately NOT compressed so a slot
	//                      browser can read title/timestamp without inflating a body
	//                      that may be several hundred megabytes
	//   [zstd frame]       every other chunk, as a single stream
	constexpr uint32 kStateFileMagic = 0x43535441; // 'CSTA'
	// Bumped whenever the body layout changes. It is checked before a single byte of guest
	// memory is touched, which is the whole point: a layout change is otherwise only caught
	// at the first mismatching chunk marker, by which time MEMR has already overwritten
	// hundreds of megabytes and there is no way back. Refusing is recoverable; corrupting
	// is not.
	constexpr uint32 kStateFormatVersion = 6;
	// 从这一版起 LATT 里带着显卡画出来的贴图。更早的 5 只少这一段，照样能读
	constexpr uint32 kStateFormatGpuTextures = 6;
	constexpr uint32 kOldestReadableStateFormatVersion = 5;

	struct StateFileHeader
	{
		uint32 magic;
		uint32 formatVersion;
		uint32 flags; // reserved, must be 0
		uint32 headSize;
		uint64 bodySizeUncompressed;
		uint64 bodySizeCompressed;
	};
	static_assert(sizeof(StateFileHeader) == 32);

	// Identifies the HLE world a state was taken in.
	//
	// A RAM snapshot carries values the host decided baked into guest memory: HLE call
	// indices patched into guest code, the addresses of HLE static data and of loaded
	// modules, and graphic pack patches. Loading is gated on each of them being the same in
	// the running world. 存档用到的模拟器函数（callable export）按符号记，所以只要这些值一样、
	// 这些函数还在，存档在别的编译版本里也能读（见 RPLLoader_CallableExportsDoState）。
	struct StateFingerprint
	{
		static constexpr uint64 kMaxCallableExports = 65536;

		uint64 titleId = 0;
		uint16 titleVersion = 0;
		uint8 isMulticoreMode = 0; // scheduler shape differs between 1-core and 3-core
		uint64 hleTableHash = 0; // names of the HLE calls registered at startup, in index order
		uint64 staticDataHash = 0; // address and size of every HLE static data block
		uint64 moduleLayoutHash = 0; // name and load address of every loaded module
		uint64 graphicPackPatchHash = 0; // active graphic packs with patches, and their presets
		uint32 trampolineBlock = 0; // block the callable export trampolines were being taken from
		// callable export 背后的模拟器函数的符号。放在文件头里，缺函数的编译版本在改动任何游戏内存之前就能拒绝这个存档
		std::vector<std::string> callableExportSymbols;

		void DoState(StateStream& s)
		{
			uint64 symbolCount = callableExportSymbols.size();
			s.Do(symbolCount);
			if (s.IsReading() && !s.HasError())
			{
				if (symbolCount > kMaxCallableExports)
				{
					s.SetError(fmt::format("State names {} callable exports, more than {}", symbolCount, kMaxCallableExports));
					return;
				}
				callableExportSymbols.resize((size_t)symbolCount);
			}
			for (std::string& symbol : callableExportSymbols)
				s.DoString(symbol);
			s.Do(titleId);
			s.Do(titleVersion);
			s.Do(isMulticoreMode);
			s.Do(hleTableHash);
			s.Do(staticDataHash);
			s.Do(moduleLayoutHash);
			s.Do(graphicPackPatchHash);
			s.Do(trampolineBlock);
		}

		// Returns an empty string when compatible, otherwise a user-facing reason.
		std::string GetIncompatibilityReason(const StateFingerprint& current) const;
	};

	struct StateHead
	{
		StateFingerprint fingerprint;
		uint64 unixTimestamp = 0;

		void DoState(StateStream& s)
		{
			fingerprint.DoState(s);
			s.Do(unixTimestamp);
		}
	};
} // namespace SaveStates
