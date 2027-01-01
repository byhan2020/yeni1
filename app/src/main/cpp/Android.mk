LOCAL_PATH := $(call my-dir)
include $(CLEAR_VARS)
LOCAL_MODULE := input_capture
LOCAL_SRC_FILES := input_capture.cpp
LOCAL_CPPFLAGS := -std=c++17 -Wall -Wextra
include $(BUILD_EXECUTABLE)
