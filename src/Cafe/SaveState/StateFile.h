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
	constexpr uint32 kStateFormatVersion = 3;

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
	// the running world.
	//
	// The state also names host functions by their offset in the emulator's own library (the
	// callable exports, see RPLLoader_CallableExportsDoState), and those offsets change with
	// every build. So a state loads only in the build that made it, identified by the commit
	// it was built from.
	struct StateFingerprint
	{
		std::string buildCommit;
		uint64 titleId = 0;
		uint16 titleVersion = 0;
		uint8 isMulticoreMode = 0; // scheduler shape differs between 1-core and 3-core
		uint64 hleTableHash = 0; // names of the HLE calls registered at startup, in index order
		uint64 staticDataHash = 0; // address and size of every HLE static data block
		uint64 moduleLayoutHash = 0; // name and load address of every loaded module
		uint64 graphicPackPatchHash = 0; // active graphic packs with patches, and their presets
		uint32 trampolineBlock = 0; // block the callable export trampolines were being taken from

		void DoState(StateStream& s)
		{
			s.DoString(buildCommit);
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
