cmake_minimum_required(VERSION 3.22)
project("mackdexadb")

set(CMAKE_CXX_STANDARD 17)
add_compile_options(-Os -fdata-sections -ffunction-sections -fno-exceptions -fno-rtti -fvisibility=hidden)
add_link_options(-Wl,--gc-sections)

find_package(boringssl REQUIRED CONFIG)
find_package(cxx REQUIRED CONFIG)

add_library(mackdexadb SHARED adb_pairing.cpp)
target_link_libraries(mackdexadb log boringssl::crypto_static cxx::cxx)
