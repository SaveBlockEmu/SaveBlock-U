#pragma once

#include <optional>

// 游戏代码会回头调用的模拟器函数（callable export，见 RPLLoader_MakePPCCallable）的符号表。
// 存档按符号记这些函数，换一个编译版本、函数在库里的位置变了，存档照样能读。
//
// 表由编译生成：android/app/build.gradle.kts 把 libCemuAndroid.so 里参数带 PPCInterpreter_t* 的函数
// （callable export 都是这样）列进资源文件 callable_symbols.txt，每行“<十六进制位置> <符号>”，应用启动时交给 Load。
namespace CallableSymbols
{
	void Load(std::string_view table);
	bool IsLoaded();

	// 库里这个位置上的函数的符号；表里没有时为 nullopt
	std::optional<std::string> SymbolAt(uint64 offset);
	// 这个符号的函数在库里的位置；表里没有时为 nullopt
	std::optional<uint64> OffsetOf(const std::string& symbol);
} // namespace CallableSymbols
