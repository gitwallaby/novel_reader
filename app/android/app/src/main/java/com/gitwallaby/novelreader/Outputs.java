package com.gitwallaby.novelreader;

/**
 * 音を出してよい出力先かどうかの決まり(Android に依存しない)。
 * 本体のスピーカー・受話口・そのほかの種類は、いつも鳴らさない。
 * 有線のイヤホンは初めから鳴らす。Bluetooth と USB 機器は、選んだものだけ鳴らす。
 */
final class Outputs {
    static final String WIRED = "wired";
    static final String BLUETOOTH = "bt";
    static final String USB = "usb";

    private Outputs() {}

    /** AudioDeviceInfo の種類の番号 → 区分。null は『いつも鳴らさない』 */
    static String kind(int type) {
        switch (type) {
            case 3:  // TYPE_WIRED_HEADSET
            case 4:  // TYPE_WIRED_HEADPHONES
            case 22: // TYPE_USB_HEADSET
                return WIRED;
            case 8:  // TYPE_BLUETOOTH_A2DP
            case 23: // TYPE_HEARING_AID
            case 26: // TYPE_BLE_HEADSET
            case 27: // TYPE_BLE_SPEAKER
            case 30: // TYPE_BLE_BROADCAST
                return BLUETOOTH;
            case 11: // TYPE_USB_DEVICE
                return USB;
            default:
                return null;
        }
    }

    static boolean defaultAllowed(String kind) {
        return WIRED.equals(kind);
    }

    /** 有線は名前が端末の名前になることがあるので、まとめて1つにする */
    static String key(String kind, String name) {
        if (WIRED.equals(kind)) return WIRED;
        return kind + ":" + (name == null ? "" : name.trim());
    }
}
