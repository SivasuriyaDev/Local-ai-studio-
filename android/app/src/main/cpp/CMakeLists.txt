cmake_minimum_required(VERSION 3.22.1)
project("devx_llama")

# Point LLAMA_CPP_DIR to a local checkout of https://github.com/ggerganov/llama.cpp
set(LLAMA_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/llama.cpp")

if(EXISTS "${LLAMA_CPP_DIR}/CMakeLists.txt")
    add_subdirectory(${LLAMA_CPP_DIR} llama_build EXCLUDE_FROM_ALL)
    add_library(devx_llama SHARED llama_jni.cpp)
    target_link_libraries(devx_llama llama log android)
else()
    message(WARNING "third_party/llama.cpp not yet cloned; building header-validated JNI stub until submodule is synced.")
    add_library(devx_llama SHARED llama_jni.cpp)
    target_compile_definitions(devx_llama PRIVATE DEVX_LLAMA_SUBMODULE_MISSING=1)
    target_link_libraries(devx_llama log android)
endif()
