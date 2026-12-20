package com.way2789.aiglass;

import android.content.Context;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.os.Build;

import java.util.List;

public class BluetoothAudioRouter {

    private final AudioManager audioManager;
    private boolean routed = false;

    public BluetoothAudioRouter(Context context) {
        this.audioManager = (AudioManager) context.getApplicationContext()
                .getSystemService(Context.AUDIO_SERVICE);
    }

    public boolean isRouted() {
        return routed;
    }

    public boolean startBluetoothVoiceRoute() {
        if (audioManager == null) return false;

        audioManager.setMode(AudioManager.MODE_IN_COMMUNICATION);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            List<AudioDeviceInfo> devices = audioManager.getAvailableCommunicationDevices();
            for (AudioDeviceInfo device : devices) {
                if (device.getType() == AudioDeviceInfo.TYPE_BLUETOOTH_SCO
                        || device.getType() == AudioDeviceInfo.TYPE_BLE_HEADSET) {
                    routed = audioManager.setCommunicationDevice(device);
                    return routed;
                }
            }
            return false;
        } else {
            audioManager.startBluetoothSco();
            audioManager.setBluetoothScoOn(true);
            routed = true;
            return true;
        }
    }

    public void stopBluetoothVoiceRoute() {
        if (audioManager == null) return;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            audioManager.clearCommunicationDevice();
        } else {
            audioManager.setBluetoothScoOn(false);
            audioManager.stopBluetoothSco();
        }
        audioManager.setMode(AudioManager.MODE_NORMAL);
        routed = false;
    }
}
