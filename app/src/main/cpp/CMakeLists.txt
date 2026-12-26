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

set(E2FS_ABI_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt_e2fs/${ANDROID_ABI}")
set(EXT2FS_LIB "${E2FS_ABI_DIR}/libext2fs.a")
set(COMERR_LIB "${E2FS_ABI_DIR}/libcom_err.a")

if(NOT EXISTS "${EXT2FS_LIB}" OR NOT EXISTS "${COMERR_LIB}")
    message(FATAL_ERROR
        "Missing prebuilt e2fsprogs in ${E2FS_ABI_DIR}. Run: "
        "python3 scripts/build_e2fsprogs.py --android-abi ${ANDROID_ABI}")
endif()

add_library(ext2fs_static STATIC IMPORTED)
set_target_properties(ext2fs_static PROPERTIES IMPORTED_LOCATION "${EXT2FS_LIB}")

add_library(com_err_static STATIC IMPORTED)
set_target_properties(com_err_static PROPERTIES IMPORTED_LOCATION "${COMERR_LIB}")

set(FATFS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt_fatfs")
if(NOT EXISTS "${FATFS_DIR}/ff.c" OR NOT EXISTS "${FATFS_DIR}/ffunicode.c")
    message(FATAL_ERROR
        "Missing FatFs sources in ${FATFS_DIR}. Run: python3 scripts/fetch_fatfs.py")
endif()

set(FATFS_SOURCES
    "${FATFS_DIR}/ff.c"
    "${FATFS_DIR}/ffunicode.c"
)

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
    ext4_jni.c
    iso_reader.c
    winiso_jni.c
    fs_fat.c
    fs_ntfs.c
    fs_ext4.c
    fs_jni.c
    ${FATFS_SOURCES}
    ${MKNTFS_SOURCES}
)

target_include_directories(rufusdroid_native PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}"
    "${PREBUILT_ABI_DIR}/include"
    "${PREBUILT_SRC_DIR}/include/ntfs-3g"
    "${PREBUILT_PATCHED_DIR}"
    "${E2FS_ABI_DIR}/include"
    "${FATFS_DIR}"
)

target_compile_definitions(rufusdroid_native PRIVATE
    HAVE_CONFIG_H
    _FILE_OFFSET_BITS=64
)

# Strict warnings on our own JNI/bridge sources
set_source_files_properties(
    rufus_block_io.c
    ntfs_jni.c
    ext4_jni.c
    iso_reader.c
    winiso_jni.c
    fs_fat.c
    fs_ntfs.c
    fs_ext4.c
    fs_jni.c
    PROPERTIES COMPILE_OPTIONS "-Wall;-Wextra;-Wno-unused-parameter"
)

# Upstream ntfsprogs sources contain legacy patterns; silence benign warnings
set_source_files_properties(
    ${MKNTFS_SOURCES}
    ${FATFS_SOURCES}
    PROPERTIES COMPILE_OPTIONS "-w;-Wno-error=incompatible-function-pointer-types;-Wno-error=implicit-function-declaration;-Wno-error=int-conversion"
)

find_library(log-lib log)

# Support 16 KB page sizes on Android 15+ arm64 devices
target_link_options(rufusdroid_native PRIVATE "-Wl,-z,max-page-size=16384")

target_link_libraries(rufusdroid_native
    ntfs3g_static
    ext2fs_static
    com_err_static
    ${log-lib}
)
