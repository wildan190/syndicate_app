#include <jni.h>
#include <android/log.h>
#include <camera/NdkCameraManager.h>
#include <camera/NdkCameraMetadata.h>
#include <camera/NdkCameraMetadataTags.h>
#include <sys/system_properties.h>
#include <vulkan/vulkan.h>

#include <algorithm>
#include <cstdint>
#include <sstream>
#include <string>
#include <vector>

namespace {
constexpr char kTag[] = "SyndicHardwareProfiler";

std::string systemProperty(const char* key) {
    char value[PROP_VALUE_MAX] = {};
    const int length = __system_property_get(key, value);
    return length > 0 ? std::string(value, static_cast<std::size_t>(length)) : std::string();
}

std::string jsonEscape(const std::string& value) {
    std::string out;
    out.reserve(value.size() + 8);
    for (const unsigned char c : value) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default: if (c >= 0x20) out += static_cast<char>(c); break;
        }
    }
    return out;
}

const char* cameraStatusName(camera_status_t status) {
    switch (status) {
        case ACAMERA_OK: return "OK";
        case ACAMERA_ERROR_INVALID_PARAMETER: return "INVALID_PARAMETER";
        case ACAMERA_ERROR_CAMERA_DISCONNECTED: return "DISCONNECTED";
        case ACAMERA_ERROR_NOT_ENOUGH_MEMORY: return "NO_MEMORY";
        case ACAMERA_ERROR_METADATA_NOT_FOUND: return "METADATA_NOT_FOUND";
        case ACAMERA_ERROR_CAMERA_IN_USE: return "IN_USE";
        case ACAMERA_ERROR_MAX_CAMERA_IN_USE: return "MAX_IN_USE";
        case ACAMERA_ERROR_CAMERA_DISABLED: return "DISABLED";
        case ACAMERA_ERROR_PERMISSION_DENIED: return "PERMISSION_DENIED";
        default: return "CAMERA_ERROR";
    }
}

bool hasCapability(const ACameraMetadata* metadata, uint8_t wanted) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, ACAMERA_REQUEST_AVAILABLE_CAPABILITIES, &entry) != ACAMERA_OK) return false;
    return std::find(entry.data.u8, entry.data.u8 + entry.count, wanted) != entry.data.u8 + entry.count;
}

std::string stringListFromNullSeparated(const uint8_t* bytes, std::size_t count) {
    std::ostringstream out;
    bool first = true;
    std::size_t start = 0;
    for (std::size_t i = 0; i <= count; ++i) {
        if (i != count && bytes[i] != 0) continue;
        if (i > start) {
            if (!first) out << ',';
            out << '"' << jsonEscape(std::string(reinterpret_cast<const char*>(bytes + start), i - start)) << '"';
            first = false;
        }
        start = i + 1;
    }
    return out.str();
}

std::string physicalIds(const ACameraMetadata* metadata) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, ACAMERA_LOGICAL_MULTI_CAMERA_PHYSICAL_IDS, &entry) != ACAMERA_OK || entry.count == 0) return "[]";
    return "[" + stringListFromNullSeparated(entry.data.u8, entry.count) + "]";
}

std::string arrayInt32(const ACameraMetadata* metadata, uint32_t tag, std::size_t expected) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, tag, &entry) != ACAMERA_OK || entry.count < expected) return "null";
    std::ostringstream out;
    out << '[';
    for (std::size_t i = 0; i < expected; ++i) out << (i ? "," : "") << entry.data.i32[i];
    out << ']';
    return out.str();
}

std::string scalarInt32(const ACameraMetadata* metadata, uint32_t tag) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, tag, &entry) != ACAMERA_OK || entry.count == 0) return "null";
    return std::to_string(entry.data.i32[0]);
}

std::string scalarByte(const ACameraMetadata* metadata, uint32_t tag) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, tag, &entry) != ACAMERA_OK || entry.count == 0) return "null";
    return std::to_string(entry.data.u8[0]);
}

std::string scalarFloat(const ACameraMetadata* metadata, uint32_t tag) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, tag, &entry) != ACAMERA_OK || entry.count == 0) return "null";
    std::ostringstream out;
    out << entry.data.f[0];
    return out.str();
}

std::string rationalArray(const ACameraMetadata* metadata, uint32_t tag, std::size_t expected) {
    ACameraMetadata_const_entry entry{};
    if (ACameraMetadata_getConstEntry(metadata, tag, &entry) != ACAMERA_OK || entry.count < expected) return "null";
    std::ostringstream out;
    out << '[';
    for (std::size_t i = 0; i < expected; ++i) {
        if (i) out << ',';
        out << '[' << entry.data.r[i].numerator << ',' << entry.data.r[i].denominator << ']';
    }
    out << ']';
    return out.str();
}

std::string cameraObject(ACameraManager* manager, const char* id, const ACameraMetadata* metadata, bool physical) {
    const bool raw = hasCapability(metadata, ACAMERA_REQUEST_AVAILABLE_CAPABILITIES_RAW);
    const bool manual = hasCapability(metadata, ACAMERA_REQUEST_AVAILABLE_CAPABILITIES_MANUAL_SENSOR);
    const bool logical = hasCapability(metadata, ACAMERA_REQUEST_AVAILABLE_CAPABILITIES_LOGICAL_MULTI_CAMERA);
    const std::string array = arrayInt32(metadata, ACAMERA_SENSOR_INFO_ACTIVE_ARRAY_SIZE, 4);
    const std::string minFocus = scalarFloat(metadata, ACAMERA_LENS_INFO_MINIMUM_FOCUS_DISTANCE);
    const std::string cfa = scalarByte(metadata, ACAMERA_SENSOR_INFO_COLOR_FILTER_ARRANGEMENT);
    const std::string white = scalarInt32(metadata, ACAMERA_SENSOR_INFO_WHITE_LEVEL);
    const std::string black = arrayInt32(metadata, ACAMERA_SENSOR_BLACK_LEVEL_PATTERN, 4);
    const std::string shading = arrayInt32(metadata, ACAMERA_LENS_INFO_SHADING_MAP_SIZE, 2);
    const std::string phys = physicalIds(metadata);
    const std::string color1 = rationalArray(metadata, ACAMERA_SENSOR_COLOR_TRANSFORM1, 9);
    const std::string color2 = rationalArray(metadata, ACAMERA_SENSOR_COLOR_TRANSFORM2, 9);
    const std::string forward1 = rationalArray(metadata, ACAMERA_SENSOR_FORWARD_MATRIX1, 9);
    const std::string forward2 = rationalArray(metadata, ACAMERA_SENSOR_FORWARD_MATRIX2, 9);
    const std::string calibration1 = rationalArray(metadata, ACAMERA_SENSOR_CALIBRATION_TRANSFORM1, 9);
    const std::string calibration2 = rationalArray(metadata, ACAMERA_SENSOR_CALIBRATION_TRANSFORM2, 9);

    std::ostringstream out;
    out << "{\"id\":\"" << jsonEscape(id) << "\",\"physical\":" << (physical ? "true" : "false")
        << ",\"raw\":" << (raw ? "true" : "false")
        << ",\"manualSensor\":" << (manual ? "true" : "false")
        << ",\"logicalMultiCamera\":" << (logical ? "true" : "false")
        << ",\"activeArray\":" << array
        << ",\"colorFilterArrangement\":" << cfa
        << ",\"minimumFocusDistanceDiopters\":" << minFocus
        << ",\"blackLevelPattern\":" << black
        << ",\"whiteLevel\":" << white
        << ",\"shadingMapSize\":" << shading
        << ",\"colorTransform1\":" << color1
        << ",\"colorTransform2\":" << color2
        << ",\"forwardMatrix1\":" << forward1
        << ",\"forwardMatrix2\":" << forward2
        << ",\"calibrationTransform1\":" << calibration1
        << ",\"calibrationTransform2\":" << calibration2
        << ",\"physicalIds\":" << phys;
    out << '}';
    return out.str();
}

std::string gpuReport() {
    VkApplicationInfo appInfo{VK_STRUCTURE_TYPE_APPLICATION_INFO};
    appInfo.pApplicationName = "SyndicateHardwareProfiler";
    appInfo.apiVersion = VK_API_VERSION_1_1;
    VkInstanceCreateInfo createInfo{VK_STRUCTURE_TYPE_INSTANCE_CREATE_INFO};
    createInfo.pApplicationInfo = &appInfo;
    VkInstance instance = VK_NULL_HANDLE;
    const VkResult created = vkCreateInstance(&createInfo, nullptr, &instance);
    if (created != VK_SUCCESS) return "{\"available\":false,\"vkResult\":" + std::to_string(created) + "}";
    uint32_t count = 0;
    vkEnumeratePhysicalDevices(instance, &count, nullptr);
    std::vector<VkPhysicalDevice> devices(count);
    if (count > 0) vkEnumeratePhysicalDevices(instance, &count, devices.data());
    std::ostringstream out;
    out << "{\"available\":" << (count > 0 ? "true" : "false") << ",\"devices\":[";
    for (uint32_t i = 0; i < count; ++i) {
        VkPhysicalDeviceProperties props{};
        vkGetPhysicalDeviceProperties(devices[i], &props);
        std::string name(props.deviceName);
        std::string architecture = "unknown";
        if (name.find("Adreno") != std::string::npos || props.vendorID == 0x5143) architecture = "qualcomm-adreno";
        else if (name.find("Xclipse") != std::string::npos) architecture = "samsung-xclipse-rdna";
        else if (name.find("Mali") != std::string::npos || props.vendorID == 0x13B5) architecture = "arm-mali";
        if (i) out << ',';
        out << "{\"name\":\"" << jsonEscape(props.deviceName) << "\",\"vendorId\":" << props.vendorID
            << ",\"deviceId\":" << props.deviceID << ",\"apiVersion\":" << props.apiVersion
            << ",\"driverVersion\":" << props.driverVersion << ",\"architecture\":\"" << architecture << "\"}";
    }
    out << "]}";
    vkDestroyInstance(instance, nullptr);
    return out.str();
}
} // namespace

extern "C" JNIEXPORT jstring JNICALL
Java_com_jetamp_syndicate_1app_data_HardwareProfiler_profileNative(JNIEnv* env, jclass) {
    std::ostringstream out;
    out << "{\"platform\":\"" << jsonEscape(systemProperty("ro.board.platform"))
        << "\",\"socModel\":\"" << jsonEscape(systemProperty("ro.soc.model"))
        << "\",\"productModel\":\"" << jsonEscape(systemProperty("ro.product.model"))
        << "\",\"gpu\":" << gpuReport() << ",\"cameras\":[";

    ACameraManager* manager = ACameraManager_create();
    ACameraIdList* ids = nullptr;
    const camera_status_t status = manager ? ACameraManager_getCameraIdList(manager, &ids) : ACAMERA_ERROR_NOT_ENOUGH_MEMORY;
    bool first = true;
    if (status == ACAMERA_OK && ids != nullptr) {
        for (int i = 0; i < ids->numCameras; ++i) {
            ACameraMetadata* metadata = nullptr;
            const camera_status_t characteristics = ACameraManager_getCameraCharacteristics(manager, ids->cameraIds[i], &metadata);
            if (characteristics != ACAMERA_OK || metadata == nullptr) {
                __android_log_print(ANDROID_LOG_WARN, kTag, "Camera %s characteristics failed: %s", ids->cameraIds[i], cameraStatusName(characteristics));
                continue;
            }
            if (!first) out << ',';
            out << cameraObject(manager, ids->cameraIds[i], metadata, false);
            first = false;
            ACameraMetadata_const_entry physicalEntry{};
            if (ACameraMetadata_getConstEntry(metadata, ACAMERA_LOGICAL_MULTI_CAMERA_PHYSICAL_IDS, &physicalEntry) == ACAMERA_OK) {
                std::size_t start = 0;
                for (std::size_t j = 0; j <= physicalEntry.count; ++j) {
                    if (j != physicalEntry.count && physicalEntry.data.u8[j] != 0) continue;
                    if (j > start) {
                        const std::string physicalId(reinterpret_cast<const char*>(physicalEntry.data.u8 + start), j - start);
                        ACameraMetadata* physicalMetadata = nullptr;
                        if (ACameraManager_getCameraCharacteristics(manager, physicalId.c_str(), &physicalMetadata) == ACAMERA_OK && physicalMetadata != nullptr) {
                            out << ',' << cameraObject(manager, physicalId.c_str(), physicalMetadata, true);
                            ACameraMetadata_free(physicalMetadata);
                        }
                    }
                    start = j + 1;
                }
            }
            ACameraMetadata_free(metadata);
        }
    }
    out << "],\"cameraStatus\":\"" << cameraStatusName(status) << "\"}";
    if (ids != nullptr) ACameraManager_deleteCameraIdList(ids);
    if (manager != nullptr) ACameraManager_delete(manager);
    const std::string report = out.str();
    return env->NewStringUTF(report.c_str());
}
