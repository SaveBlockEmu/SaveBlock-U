#include "Cafe/SaveState/CallableSymbols.h"

#include <charconv>
#include <unordered_map>

namespace CallableSymbols
{
	namespace
	{
		// 应用启动时写一次，之后只读
		std::unordered_map<uint64, std::string> s_symbolAt;
		std::unordered_map<std::string, uint64> s_offsetOf;
		bool s_loaded = false;
	} // namespace

	void Load(std::string_view table)
	{
		cemu_assert(!s_loaded);
		while (!table.empty())
		{
			const size_t end = table.find('\n');
			const std::string_view line = table.substr(0, end);
			table = end == std::string_view::npos ? std::string_view() : table.substr(end + 1);
			if (line.empty())
				continue;
			const size_t space = line.find(' ');
			cemu_assert(space != std::string_view::npos);
			uint64 offset = 0;
			const auto [ptr, ec] = std::from_chars(line.data(), line.data() + space, offset, 16);
			cemu_assert(ec == std::errc() && ptr == line.data() + space);
			std::string symbol(line.substr(space + 1));
			s_offsetOf.emplace(symbol, offset);
			s_symbolAt.emplace(offset, std::move(symbol));
		}
		s_loaded = true;
		cemuLog_log(LogType::Force, "Save state: {} callable symbols", s_symbolAt.size());
		// 只用于测试：多一段代码，让后面的函数在库里的位置移动，检验新版本能不能读旧存档
		cemuLog_log(LogType::Force, "Save state: cross-build test build, first symbol {}", s_symbolAt.empty() ? std::string() : s_symbolAt.begin()->second);
	}

	bool IsLoaded()
	{
		return s_loaded;
	}

	std::optional<std::string> SymbolAt(uint64 offset)
	{
		const auto it = s_symbolAt.find(offset);
		return it == s_symbolAt.end() ? std::nullopt : std::optional(it->second);
	}

	std::optional<uint64> OffsetOf(const std::string& symbol)
	{
		const auto it = s_offsetOf.find(symbol);
		return it == s_offsetOf.end() ? std::nullopt : std::optional(it->second);
	}
} // namespace CallableSymbols
