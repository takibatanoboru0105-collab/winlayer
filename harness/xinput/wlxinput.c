// WinLayer virtual XInput controller.
// Reads controller state from Z:\root\xinput.state (written by the
// harness touch overlay) and reports it as XInput controller 0.
// State file (16 bytes, little-endian):
//   u32 packet, u16 buttons, u8 lt, u8 rt, i16 lx, ly, rx, ry
#include <windows.h>
#include <stdint.h>
#include <string.h>

typedef struct {
    WORD wButtons;
    BYTE bLeftTrigger;
    BYTE bRightTrigger;
    SHORT sThumbLX;
    SHORT sThumbLY;
    SHORT sThumbRX;
    SHORT sThumbRY;
} XINPUT_GAMEPAD;

typedef struct {
    DWORD dwPacketNumber;
    XINPUT_GAMEPAD Gamepad;
} XINPUT_STATE;

typedef struct {
    WORD wLeftMotorSpeed;
    WORD wRightMotorSpeed;
} XINPUT_VIBRATION;

typedef struct {
    BYTE Type;
    BYTE SubType;
    WORD Flags;
    XINPUT_GAMEPAD Gamepad;
    XINPUT_VIBRATION Vibration;
} XINPUT_CAPABILITIES;

typedef struct {
    BYTE BatteryType;
    BYTE BatteryLevel;
} XINPUT_BATTERY_INFORMATION;

typedef struct {
    WORD VirtualKey;
    WCHAR Unicode;
    WORD Flags;
    BYTE UserIndex;
    BYTE HidCode;
} XINPUT_KEYSTROKE;

struct wl_state {
    uint32_t packet;
    uint16_t buttons;
    uint8_t lt, rt;
    int16_t lx, ly, rx, ry;
};

static void wl_log(const char *msg);
static int read_state(struct wl_state *out) {
    HANDLE h = CreateFileA("C:\\windows\\temp\\xinput.state", GENERIC_READ,
                           FILE_SHARE_READ | FILE_SHARE_WRITE, NULL,
                           OPEN_EXISTING, FILE_ATTRIBUTE_NORMAL, NULL);
    if (h == INVALID_HANDLE_VALUE) return 0;
    DWORD got = 0;
    BOOL ok = ReadFile(h, out, sizeof(*out), &got, NULL);
    CloseHandle(h);
    return ok && got == sizeof(*out);
}

DWORD WINAPI XInputGetState(DWORD dwUserIndex, XINPUT_STATE *pState) {
    static int logged = 0;
    if (!logged) { logged = 1; wl_log("XInputGetState called\n"); }
    if (dwUserIndex != 0) return ERROR_DEVICE_NOT_CONNECTED;
    struct wl_state s;
    memset(&s, 0, sizeof(s));
    read_state(&s);
    pState->dwPacketNumber = s.packet;
    pState->Gamepad.wButtons = s.buttons;
    pState->Gamepad.bLeftTrigger = s.lt;
    pState->Gamepad.bRightTrigger = s.rt;
    pState->Gamepad.sThumbLX = s.lx;
    pState->Gamepad.sThumbLY = s.ly;
    pState->Gamepad.sThumbRX = s.rx;
    pState->Gamepad.sThumbRY = s.ry;
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputSetState(DWORD dwUserIndex, XINPUT_VIBRATION *pVibration) {
    (void)pVibration;
    return dwUserIndex == 0 ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}

DWORD WINAPI XInputGetCapabilities(DWORD dwUserIndex, DWORD dwFlags,
                                   XINPUT_CAPABILITIES *pCapabilities) {
    (void)dwFlags;
    if (dwUserIndex != 0) return ERROR_DEVICE_NOT_CONNECTED;
    memset(pCapabilities, 0, sizeof(*pCapabilities));
    pCapabilities->Type = 1;    // XINPUT_DEVTYPE_GAMEPAD
    pCapabilities->SubType = 1; // XINPUT_DEVSUBTYPE_GAMEPAD
    pCapabilities->Gamepad.bLeftTrigger = 255;
    pCapabilities->Gamepad.bRightTrigger = 255;
    pCapabilities->Gamepad.sThumbLX = 32767;
    pCapabilities->Gamepad.sThumbLY = 32767;
    pCapabilities->Gamepad.sThumbRX = 32767;
    pCapabilities->Gamepad.sThumbRY = 32767;
    pCapabilities->Vibration.wLeftMotorSpeed = 65535;
    pCapabilities->Vibration.wRightMotorSpeed = 65535;
    return ERROR_SUCCESS;
}

void WINAPI XInputEnable(BOOL enable) { (void)enable; }

DWORD WINAPI XInputGetBatteryInformation(DWORD dwUserIndex, BYTE devType,
                                         XINPUT_BATTERY_INFORMATION *pBattery) {
    (void)devType;
    if (dwUserIndex != 0) return ERROR_DEVICE_NOT_CONNECTED;
    pBattery->BatteryType = 1;  // BATTERY_TYPE_WIRED
    pBattery->BatteryLevel = 3; // BATTERY_LEVEL_FULL
    return ERROR_SUCCESS;
}

DWORD WINAPI XInputGetKeystroke(DWORD dwUserIndex, DWORD dwReserved,
                                XINPUT_KEYSTROKE *pKeystroke) {
    (void)dwReserved; (void)pKeystroke;
    if (dwUserIndex != 0) return ERROR_DEVICE_NOT_CONNECTED;
    return ERROR_EMPTY;
}

DWORD WINAPI XInputGetAudioDeviceIds(DWORD dwUserIndex,
                                     LPWSTR pRenderDeviceId, UINT *pRenderCount,
                                     LPWSTR pCaptureDeviceId, UINT *pCaptureCount) {
    (void)pRenderDeviceId; (void)pCaptureDeviceId;
    if (pRenderCount) *pRenderCount = 0;
    if (pCaptureCount) *pCaptureCount = 0;
    return dwUserIndex == 0 ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}

// Undocumented ordinal exports some engines probe for.
DWORD WINAPI XInputGetStateEx(DWORD dwUserIndex, XINPUT_STATE *pState) {
    return XInputGetState(dwUserIndex, pState);
}
DWORD WINAPI XInputWaitForGuideButton(DWORD dwUserIndex, DWORD dwFlag, LPVOID pVoid) {
    (void)dwFlag; (void)pVoid;
    return dwUserIndex == 0 ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}
DWORD WINAPI XInputCancelGuideButtonWait(DWORD dwUserIndex) {
    return dwUserIndex == 0 ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}
DWORD WINAPI XInputPowerOffController(DWORD dwUserIndex) {
    return dwUserIndex == 0 ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}
DWORD WINAPI XInputGetBaseBusInformation(DWORD dwUserIndex, LPVOID pInfo) {
    (void)pInfo;
    return dwUserIndex == 0 ? ERROR_SUCCESS : ERROR_DEVICE_NOT_CONNECTED;
}
DWORD WINAPI XInputGetCapabilitiesEx(DWORD a, DWORD dwUserIndex, DWORD dwFlags,
                                     XINPUT_CAPABILITIES *pCapabilities) {
    (void)a;
    return XInputGetCapabilities(dwUserIndex, dwFlags, pCapabilities);
}

static void wl_log(const char *msg) {
    HANDLE h = CreateFileA("C:\\windows\\temp\\xinput.log", FILE_APPEND_DATA,
                           FILE_SHARE_READ | FILE_SHARE_WRITE, NULL,
                           OPEN_ALWAYS, FILE_ATTRIBUTE_NORMAL, NULL);
    if (h == INVALID_HANDLE_VALUE) return;
    DWORD w = 0;
    WriteFile(h, msg, (DWORD)strlen(msg), &w, NULL);
    CloseHandle(h);
}

BOOL WINAPI DllMain(HINSTANCE hinst, DWORD reason, LPVOID reserved) {
    (void)hinst; (void)reserved;
    if (reason == DLL_PROCESS_ATTACH) wl_log("wlxinput loaded\n");
    return TRUE;
}
