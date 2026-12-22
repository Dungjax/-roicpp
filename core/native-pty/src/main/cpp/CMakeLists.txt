cmake_minimum_required(VERSION 3.22.1)
project(roicpp_pty LANGUAGES CXX)

add_library(roicpp_pty SHARED
    pty_jni.cpp
)

target_compile_features(roicpp_pty PRIVATE cxx_std_17)
target_compile_options(roicpp_pty PRIVATE -Wall -Wextra -O2)

find_library(log-lib log)

target_link_libraries(roicpp_pty
    ${log-lib}
)
