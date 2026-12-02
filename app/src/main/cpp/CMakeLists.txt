# RAW photos for the editor: LibRaw (LGPL 2.1, https://www.libraw.org) as its own shared library,
# libraw.so, unmodified and replaceable as the LGPL asks, and Lumen's small JNI wrapper
# (liblumen_raw.so, Apache 2.0), which calls it only through LibRaw's C interface.
#
# LibRaw is downloaded at a fixed release and checked against its SHA-256; nothing of it is kept
# in this repository. Its source: https://github.com/LibRaw/LibRaw/archive/refs/tags/0.22.3.tar.gz
cmake_minimum_required(VERSION 3.22)
project(lumen_raw C CXX)

include(FetchContent)
FetchContent_Declare(
    libraw
    URL https://github.com/LibRaw/LibRaw/archive/refs/tags/0.22.3.tar.gz
    URL_HASH SHA256=7edf96c5b70cff88980a02ab0fc8af125cb6a4a377985573c654439d9d02355c
    # LibRaw has no CMake build of its own: only download it.
    SOURCE_SUBDIR none
)
FetchContent_MakeAvailable(libraw)

# The sources LibRaw's own Makefile.am builds into the library, in its order.
set(LIBRAW_SOURCES
    src/libraw_c_api.cpp src/libraw_datastream.cpp
    src/decoders/canon_600.cpp src/decoders/crx.cpp src/decoders/pana8.cpp src/decoders/decoders_dcraw.cpp
    src/decoders/sonycc.cpp src/decompressors/losslessjpeg.cpp src/decoders/decoders_libraw_dcrdefs.cpp
    src/decoders/olympus14.cpp src/decoders/decoders_libraw.cpp src/decoders/dng.cpp src/decoders/fp_dng.cpp
    src/decoders/fuji_compressed.cpp src/decoders/generic.cpp src/decoders/kodak_decoders.cpp
    src/decoders/load_mfbacks.cpp src/decoders/smal.cpp src/decoders/unpack_thumb.cpp src/decoders/unpack.cpp
    src/demosaic/aahd_demosaic.cpp src/demosaic/ahd_demosaic.cpp src/demosaic/dcb_demosaic.cpp
    src/demosaic/dht_demosaic.cpp src/demosaic/misc_demosaic.cpp src/demosaic/xtrans_demosaic.cpp
    src/integration/dngsdk_glue.cpp src/integration/rawspeed_glue.cpp
    src/metadata/adobepano.cpp src/metadata/canon.cpp src/metadata/ciff.cpp src/metadata/cr3_parser.cpp
    src/metadata/epson.cpp src/metadata/exif_gps.cpp src/metadata/fuji.cpp src/metadata/identify_tools.cpp
    src/metadata/identify.cpp src/metadata/kodak.cpp src/metadata/leica.cpp src/metadata/makernotes.cpp
    src/metadata/mediumformat.cpp src/metadata/minolta.cpp src/metadata/misc_parsers.cpp src/metadata/nikon.cpp
    src/metadata/normalize_model.cpp src/metadata/olympus.cpp src/metadata/hasselblad_model.cpp
    src/metadata/p1.cpp src/metadata/pentax.cpp src/metadata/samsung.cpp src/metadata/sony.cpp src/metadata/tiff.cpp
    src/postprocessing/aspect_ratio.cpp src/postprocessing/dcraw_process.cpp src/postprocessing/mem_image.cpp
    src/postprocessing/postprocessing_aux.cpp src/postprocessing/postprocessing_utils_dcrdefs.cpp
    src/postprocessing/postprocessing_utils.cpp
    src/preprocessing/ext_preprocess.cpp src/preprocessing/raw2image.cpp src/preprocessing/subtract_black.cpp
    src/tables/cameralist.cpp src/tables/colorconst.cpp src/tables/colordata.cpp src/tables/wblists.cpp
    src/utils/curves.cpp src/utils/decoder_info.cpp src/utils/init_close_utils.cpp src/utils/open.cpp
    src/utils/phaseone_processing.cpp src/utils/read_utils.cpp src/utils/thumb_utils.cpp
    src/utils/utils_dcraw.cpp src/utils/utils_libraw.cpp
    src/write/apply_profile.cpp src/write/file_write.cpp src/write/tiff_writer.cpp
    src/x3f/x3f_parse_process.cpp src/x3f/x3f_utils_patched.cpp
)
list(TRANSFORM LIBRAW_SOURCES PREPEND "${libraw_SOURCE_DIR}/")

add_library(raw SHARED ${LIBRAW_SOURCES})
target_include_directories(raw PUBLIC "${libraw_SOURCE_DIR}")
# Deflate-compressed DNGs through the NDK's zlib; no lossy-JPEG DNGs, colour profiles or JPEG 2000.
target_compile_definitions(raw PRIVATE USE_ZLIB NO_JPEG NO_LCMS NO_JASPER LIBRAW_NODLL)
target_compile_options(raw PRIVATE -O3 -w)
target_link_libraries(raw z)

add_library(lumen_raw SHARED lumen_raw.cpp)
target_compile_options(lumen_raw PRIVATE -O3 -Wall)
target_link_libraries(lumen_raw raw jnigraphics log)
