cmake_minimum_required(VERSION 3.22.1)
project(rufusdroid_native C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

set(PREBUILT_ABI_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}")
set(PREBUILT_SRC_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/src/ntfs-3g")
set(PREBUILT_PATCHED_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/patched_ntfsprogs")
set(NTFS3G_LIB "${PREBUILT_ABI_DIR}/libntfs-3g.a")

if(NOT EXISTS "${NTFS3G_LIB}")
    message(FATAL_ERROR
        "Missing prebuilt ${NTFS3G_LIB}. Run: "
        "python3 scripts/build_ntfs3g.py --android-abi ${ANDROID_ABI}")
endif()

add_library(ntfs3g_static STATIC IMPORTED)
set_target_properties(ntfs3g_static PROPERTIES IMPORTED_LOCATION "${NTFS3G_LIB}")

set(MKNTFS_SOURCES
    "${PREBUILT_PATCHED_DIR}/mkntfs.c"
    "${PREBUILT_PATCHED_DIR}/attrdef.c"
    "${PREBUILT_PATCHED_DIR}/boot.c"
    "${PREBUILT_PATCHED_DIR}/sd.c"
    "${PREBUILT_PATCHED_DIR}/utils.c"
)

add_library(rufusdroid_native SHARED
    rufus_block_io.c
    ntfs_jni.c
    ${MKNTFS_SOURCES}
)

target_include_directories(rufusdroid_native PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${PREBUILT_ABI_DIR}/include"
    "${PREBUILT_SRC_DIR}/include/ntfs-3g"
    "${PREBUILT_PATCHED_DIR}"
)

target_compile_definitions(rufusdroid_native PRIVATE
    HAVE_CONFIG_H
    _FILE_OFFSET_BITS=64
)

# Strict warnings on our own JNI/bridge sources
set_source_files_properties(
    rufus_block_io.c
    ntfs_jni.c
    PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra;-Wno-unused-parameter"
)

# Upstream ntfsprogs sources contain legacy patterns; silence benign warnings
set_source_files_properties(
    ${MKNTFS_SOURCES}
    PROPERTIES COMPILE_OPTIONS "-w;-Wno-error=incompatible-function-pointer-types;-Wno-error=implicit-function-declaration;-Wno-error=int-conversion"
)

find_library(log-lib log)

# Support 16 KB page sizes on Android 15+ arm64 devices
target_link_options(rufusdroid_native PRIVATE "-Wl,-z,max-page-size=16384")

target_link_libraries(rufusdroid_native
    ntfs3g_static
    ${log-lib}
)
