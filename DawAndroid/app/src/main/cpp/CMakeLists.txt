cmake_minimum_required(VERSION 3.22.1)
project(dawengine)

find_package(oboe REQUIRED CONFIG)

add_library(dawengine SHARED
        native-lib.cpp
        AudioEngine.cpp)

target_link_libraries(dawengine
        oboe::oboe
        log
        android)
