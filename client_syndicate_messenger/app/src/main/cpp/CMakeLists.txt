cmake_minimum_required(VERSION 3.22.1)

project("syndic_security")

add_library(
    syndic_security
    SHARED
    syndic_security.cpp
)

find_library(
    log-lib
    log
)

target_link_libraries(
    syndic_security
    ${log-lib}
)
