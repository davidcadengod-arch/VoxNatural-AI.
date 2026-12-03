cmake_minimum_required(VERSION 3.22.1)
project(vox_moss_tokenizer LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)
set(SPM_ENABLE_SHARED OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_TCMALLOC OFF CACHE BOOL "" FORCE)
set(SPM_ENABLE_NFKC_COMPILE OFF CACHE BOOL "" FORCE)
add_subdirectory(sentencepiece EXCLUDE_FROM_ALL)

add_library(vox_moss_tokenizer SHARED tokenizer.cpp)
target_include_directories(vox_moss_tokenizer PRIVATE sentencepiece/src)
target_link_libraries(vox_moss_tokenizer PRIVATE sentencepiece-static log)
