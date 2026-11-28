cmake_minimum_required(VERSION 3.22.1)
project("devx_llama")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# Point LLAMA_CPP_DIR to pinned checkout of https://github.com/ggml-org/llama.cpp (tag b4800)
set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp")

if(EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)
    set(LLAMA_BUILD_COMMON OFF CACHE BOOL "" FORCE)
    set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
    set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
    set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
    set(GGML_NATIVE OFF CACHE BOOL "" FORCE)

    add_subdirectory(${LLAMA_CPP_DIR} llama_build EXCLUDE_FROM_ALL)
    add_library(devx_llama SHARED llama_jni.cpp)
    target_include_directories(devx_llama PRIVATE
        ${LLAMA_CPP_DIR}/include
        ${LLAMA_CPP_DIR}/ggml/include
    )
    target_link_libraries(devx_llama llama ggml log android)
else()
    message(WARNING "third_party/llama.cpp not found; building stub until llama.cpp is synced.")
    add_library(devx_llama SHARED llama_jni.cpp)
    target_compile_definitions(devx_llama PRIVATE DEVX_LLAMA_SUBMODULE_MISSING=1)
    target_link_libraries(devx_llama log android)
endif()
