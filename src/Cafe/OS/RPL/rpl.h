#pragma once

struct RPLModule;

#define RPL_INVALID_HANDLE		0xFFFFFFFF

void RPLLoader_InitState();
void RPLLoader_UnloadAll();

uint8* RPLLoader_AllocateTrampolineCodeSpace(sint32 size);

MPTR RPLLoader_AllocateCodeSpace(uint32 size, uint32 alignment);

uint32 RPLLoader_GetMaxCodeOffset();
uint32 RPLLoader_GetDataAllocatorAddr();

RPLModule* RPLLoader_LoadFromMemory(uint8* rplData, sint32 size, std::string_view name);
uint32 rpl_mapHLEImport(RPLModule* rplLoaderContext, const char* rplName, const char* funcName, bool functionMustExist);
void RPLLoader_Link();

MPTR RPLLoader_FindRPLExport(RPLModule* rplLoaderContext, const char* symbolName, bool isData);
uint32 RPLLoader_GetModuleEntrypoint(RPLModule* rplLoaderContext);

void RPLLoader_SetMainModule(RPLModule* rplLoaderContext);
uint32 RPLLoader_GetMainModuleHandle();

void RPLLoader_CallEntrypoints();
void RPLLoader_CallCoreinitEntrypoint();
void RPLLoader_NotifyControlPassedToApplication();

void RPLLoader_AddDependency(std::string_view name, bool isMainExecutable = false);
void RPLLoader_RemoveDependency(uint32 handle);
bool RPLLoader_HasDependency(std::string_view name);
void RPLLoader_UpdateDependencies();

void RPLLoader_LoadCoreinit();

uint32 RPLLoader_GetHandleByModuleName(const char* name);
const std::string RPLLoader_GetModuleNameByHandle(uint32 handle);
uint32 RPLLoader_GetMaxTLSModuleIndex();
bool RPLLoader_GetTLSDataByTLSIndex(sint16 tlsModuleIndex, uint8** tlsData, sint32* tlsSize);

uint32 RPLLoader_FindModuleOrHLEExport(uint32 moduleHandle, bool isData, const char* exportName);

uint32 RPLLoader_GetSDA1Base();
uint32 RPLLoader_GetSDA2Base();

std::span<RPLModule*> RPLLoader_GetModuleList();
RPLModule* RPLLoader_GetModuleByName(std::string_view name);

MEMPTR<void> RPLLoader_AllocateCodeCaveMem(uint32 alignment, uint32 size);
void RPLLoader_ReleaseCodeCaveMem(MEMPTR<void> addr);

// exports

uint32 RPLLoader_MakePPCCallable(void(*ppcCallableExport)(struct PPCInterpreter_t* hCPU));

// save states

namespace SaveStates
{
	class StateStream;
}

// Where the loader put things in guest memory. A state's guest memory only makes sense in a world
// whose modules sit at the same addresses, so this travels in the state header and is compared
// before anything is restored.
struct RPLLoaderLayout
{
	struct Module
	{
		std::string name;
		MPTR textBase{};
		MPTR dataBase{};
		bool operator==(const Module&) const = default;
	};
	std::vector<Module> modules;
	// block the trampoline allocator was filling; it must exist in the loading world too
	MPTR trampolineBlock{};
};

RPLLoaderLayout RPLLoader_GetLayout();
bool RPLLoader_OwnsTrampolineBlock(MPTR blockAddress);
void RPLLoader_CallableExportsDoState(SaveStates::StateStream& s);
// 现有 callable export 背后的函数的符号（CallableSymbols）。某个函数不在符号表里时，[missing] 写明是哪个
std::vector<std::string> RPLLoader_GetCallableExportSymbols(std::string& missing);

// elf loader

uint32 ELF_LoadFromMemory(uint8* elfData, sint32 size, const char* name);