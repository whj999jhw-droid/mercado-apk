cmake_minimum_required(VERSION 3.22.1)

project("OnePlusESimLPA")

add_library(native-esim SHARED native-lib.cpp)

find_library(log-lib log)
target_link_libraries(native-esim ${log-lib})
