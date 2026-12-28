// What io_file.cpp needs from the rest of the core and the test never reaches.
#include <cstdlib>
#include <filesystem>
#include <string>

void unreachable_impl() {
    std::abort();
}
void assert_fail_impl() {
    std::abort();
}
namespace Common {
std::string GetLastErrorMsg() {
    return {};
}
namespace FS {
std::string PathToUTF8String(const std::filesystem::path& path) {
    return path.string();
}
} // namespace FS
} // namespace Common
