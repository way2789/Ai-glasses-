package com.way2789.aiglass;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattDescriptor;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.content.Context;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class BleGlassesTransport implements MainActivity.GlassesTransport {

    public interface BleUiListener {
        void onDeviceDiscovered(BluetoothDevice device, String displayLabel);
        void onConnectionState(String statusText);
        void onGattDumpReady(String uuidReport);
        void onNotificationReceived(String uuid, String hexData);

        /**
         * v1.3: photo data received from the glasses. Implementations can forward it straight to
         * the resident Gemini pipeline (MainActivity.onPhotoReceived).
         */
        default void onPhotoReceived(Uri photoUri) {}
    }

    private static final long SCAN_TIMEOUT_MS = 10_000L;
    private static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    // v1.3 BLE photo receive hook.
    // Packet framing over a GATT notify/indicate characteristic:
    //   START : 'A' 'G' 'P' 'H' 0x01 [4-byte big-endian total size]
    //   DATA  : 'A' 'G' 'P' 'H' 0x02 [chunk bytes...]
    //   END   : 'A' 'G' 'P' 'H' 0x03
    // A single packet starting with a JPEG SOI (FF D8 FF) is also accepted as a complete photo.
    private static final byte[] PHOTO_MAGIC = {'A', 'G', 'P', 'H'};
    private static final int PHOTO_PKT_START = 0x01;
    private static final int PHOTO_PKT_DATA = 0x02;
    private static final int PHOTO_PKT_END = 0x03;
    private static final int MAX_PHOTO_BYTES = 8 * 1024 * 1024;

    private final Context context;
    private final BluetoothAdapter bluetoothAdapter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Map<String, BluetoothDevice> discoveredDevices = new LinkedHashMap<>();

    private BluetoothLeScanner scanner;
    private BluetoothGatt currentGatt;
    private BleUiListener uiListener;
    private boolean scanning = false;

    private final ByteArrayOutputStream photoAssembly = new ByteArrayOutputStream();
    private int photoExpectedBytes = -1;

    public BleGlassesTransport(Context context) {
        this.context = context.getApplicationContext();
        BluetoothManager bm = (BluetoothManager) this.context.getSystemService(Context.BLUETOOTH_SERVICE);
        this.bluetoothAdapter = (bm != null) ? bm.getAdapter() : null;
    }

    public void setUiListener(BleUiListener listener) {
        this.uiListener = listener;
    }

    @Override
    public String getModeName() {
        return "BLE Glasses Transport";
    }

    @Override
    public void connect() {
        startScan();
    }

    @SuppressLint("MissingPermission")
    @Override
    public void disconnect() {
        stopScan();
        if (currentGatt != null) {
            currentGatt.disconnect();
            currentGatt.close();
            currentGatt = null;
        }
    }

    @SuppressLint("MissingPermission")
    public void startScan() {
        if (bluetoothAdapter == null || !bluetoothAdapter.isEnabled()) {
            notifyStatus("블루투스가 꺼져 있거나 지원되지 않습니다.");
            return;
        }
        scanner = bluetoothAdapter.getBluetoothLeScanner();
        if (scanner == null) {
            notifyStatus("BLE 스캐너를 가져올 수 없습니다.");
            return;
        }
        discoveredDevices.clear();
        scanning = true;
        notifyStatus("BLE 주변 기기 스캔 중 (10초)...");
        scanner.startScan(scanCallback);

        mainHandler.postDelayed(this::stopScan, SCAN_TIMEOUT_MS);
    }

    @SuppressLint("MissingPermission")
    public void stopScan() {
        if (scanning && scanner != null) {
            try {
                scanner.stopScan(scanCallback);
            } catch (Exception ignored) {
            }
            scanning = false;
            notifyStatus("BLE 스캔 완료 (" + discoveredDevices.size() + "대 발견)");
        }
    }

    @SuppressLint("MissingPermission")
    public void connectAndInspectGatt(BluetoothDevice device) {
        stopScan();
        if (currentGatt != null) {
            currentGatt.disconnect();
            currentGatt.close();
            currentGatt = null;
        }
        String name = safeName(device);
        notifyStatus(name + " 연결 및 GATT 조회 중...");
        currentGatt = device.connectGatt(context, false, gattCallback);
    }

    @SuppressLint("MissingPermission")
    public boolean subscribeCharacteristic(UUID serviceUuid, UUID charUuid) {
        if (currentGatt == null) {
            notifyStatus("연결된 GATT 기기가 없습니다.");
            return false;
        }
        BluetoothGattService service = currentGatt.getService(serviceUuid);
        if (service == null) return false;
        BluetoothGattCharacteristic ch = service.getCharacteristic(charUuid);
        if (ch == null) return false;

        int props = ch.getProperties();
        boolean isNotify = (props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0;
        boolean isIndicate = (props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0;
        if (!isNotify && !isIndicate) {
            notifyStatus("해당 Characteristic은 Notify/Indicate를 지원하지 않습니다.");
            return false;
        }

        currentGatt.setCharacteristicNotification(ch, true);
        BluetoothGattDescriptor descriptor = ch.getDescriptor(CCCD_UUID);
        if (descriptor == null) {
            notifyStatus("CCCD(0x2902) 디스크립터가 없습니다.");
            return false;
        }

        byte[] value = isNotify
                ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = currentGatt.writeDescriptor(descriptor, value);
            return res == BluetoothGatt.GATT_SUCCESS;
        } else {
            descriptor.setValue(value);
            return currentGatt.writeDescriptor(descriptor);
        }
    }

    @SuppressLint("MissingPermission")
    public boolean writeCommand(UUID serviceUuid, UUID charUuid, byte[] payload, boolean withResponse) {
        if (currentGatt == null || payload == null) return false;
        BluetoothGattService service = currentGatt.getService(serviceUuid);
        if (service == null) return false;
        BluetoothGattCharacteristic ch = service.getCharacteristic(charUuid);
        if (ch == null) return false;

        int writeType = withResponse
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = currentGatt.writeCharacteristic(ch, payload, writeType);
            return res == BluetoothGatt.GATT_SUCCESS;
        } else {
            ch.setWriteType(writeType);
            ch.setValue(payload);
            return currentGatt.writeCharacteristic(ch);
        }
    }

    private final ScanCallback scanCallback = new ScanCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            if (device == null) return;
            String addr = device.getAddress();
            if (discoveredDevices.containsKey(addr)) return;

            discoveredDevices.put(addr, device);
            String label = safeName(device) + " (" + addr + ")  RSSI " + result.getRssi();
            if (uiListener != null) {
                mainHandler.post(() -> uiListener.onDeviceDiscovered(device, label));
            }
        }

        @Override
        public void onScanFailed(int errorCode) {
            scanning = false;
            notifyStatus("BLE 스캔 실패 (error=" + errorCode + ")");
        }
    };

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                notifyStatus("연결됨: GATT 서비스 검색 중...");
                gatt.discoverServices();
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                notifyStatus("연결 해제됨 (status=" + status + ")");
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            if (status != BluetoothGatt.GATT_SUCCESS) {
                notifyStatus("GATT 서비스 검색 실패 (status=" + status + ")");
                return;
            }
            StringBuilder report = new StringBuilder();
            report.append("DEVICE: ").append(safeName(gatt.getDevice()))
                    .append(" (").append(gatt.getDevice().getAddress()).append(")\n");

            for (BluetoothGattService service : gatt.getServices()) {
                report.append("\n[SERVICE] ").append(service.getUuid()).append("\n");
                for (BluetoothGattCharacteristic ch : service.getCharacteristics()) {
                    report.append("  └ [CHAR] ").append(ch.getUuid())
                            .append("  props=").append(formatProperties(ch.getProperties()))
                            .append("\n");
                }
            }
            final String finalText = report.toString();
            notifyStatus("GATT UUID 조회 완료");
            if (uiListener != null) {
                mainHandler.post(() -> uiListener.onGattDumpReady(finalText));
            }
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic, byte[] value) {
            emitNotify(characteristic.getUuid().toString(), value);
        }

        @Override
        public void onCharacteristicChanged(BluetoothGatt gatt, BluetoothGattCharacteristic characteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                emitNotify(characteristic.getUuid().toString(), characteristic.getValue());
            }
        }
    };

    private void emitNotify(String uuid, byte[] data) {
        if (data == null) return;
        // v1.3: BLE image packets go to the photo pipeline instead of the hex log.
        if (handlePhotoPacket(data)) return;
        if (uiListener == null) return;
        String hex = bytesToHex(data);
        mainHandler.post(() -> uiListener.onNotificationReceived(uuid, hex));
    }

    /**
     * Entry point for future glasses audio/photo streams: feed a raw notification packet here.
     * Photo packets are assembled and delivered through {@link BleUiListener#onPhotoReceived(Uri)}.
     */
    public void feedPhotoPacket(byte[] packet) {
        if (packet == null) return;
        byte[] copy = packet.clone();
        mainHandler.post(() -> handlePhotoPacket(copy));
    }

    /** Returns true when the packet belongs to the photo transfer protocol (handled or accepted). */
    private boolean handlePhotoPacket(byte[] data) {
        if (data == null || data.length == 0) return false;
        // Single complete JPEG packet.
        if (data.length >= 3 && (data[0] & 0xFF) == 0xFF && (data[1] & 0xFF) == 0xD8 && (data[2] & 0xFF) == 0xFF) {
            return saveAssembledPhoto(data, data.length);
        }
        if (data.length < 5) return false;
        if (data[0] != PHOTO_MAGIC[0] || data[1] != PHOTO_MAGIC[1]
                || data[2] != PHOTO_MAGIC[2] || data[3] != PHOTO_MAGIC[3]) {
            return false;
        }
        int type = data[4] & 0xFF;
        if (type == PHOTO_PKT_START) {
            if (data.length < 9) return true;
            int total = ((data[5] & 0xFF) << 24) | ((data[6] & 0xFF) << 16)
                    | ((data[7] & 0xFF) << 8) | (data[8] & 0xFF);
            if (total <= 0 || total > MAX_PHOTO_BYTES) {
                resetPhotoAssembly();
                return true;
            }
            photoAssembly.reset();
            photoExpectedBytes = total;
            if (data.length > 9) {
                photoAssembly.write(data, 9, data.length - 9);
            }
            return true;
        }
        if (type == PHOTO_PKT_DATA) {
            if (photoExpectedBytes <= 0) return true;
            int len = data.length - 5;
            if (photoAssembly.size() + len > MAX_PHOTO_BYTES) {
                resetPhotoAssembly();
                return true;
            }
            photoAssembly.write(data, 5, len);
            if (photoAssembly.size() >= photoExpectedBytes) {
                byte[] all = photoAssembly.toByteArray();
                int expected = photoExpectedBytes;
                resetPhotoAssembly();
                saveAssembledPhoto(all, expected);
            }
            return true;
        }
        if (type == PHOTO_PKT_END) {
            if (photoExpectedBytes > 0 && photoAssembly.size() > 0) {
                byte[] all = photoAssembly.toByteArray();
                int expected = photoExpectedBytes;
                resetPhotoAssembly();
                saveAssembledPhoto(all, expected);
            } else {
                resetPhotoAssembly();
            }
            return true;
        }
        return false;
    }

    private void resetPhotoAssembly() {
        photoAssembly.reset();
        photoExpectedBytes = -1;
    }

    private boolean saveAssembledPhoto(byte[] bytes, int length) {
        try {
            int len = Math.min(length, bytes.length);
            if (len <= 0) return false;
            File dir = ApkFileProvider.glassPhotoDir(context);
            if (!dir.exists() && !dir.mkdirs()) {
                notifyStatus("글래스 사진 폴더를 만들 수 없습니다.");
                return false;
            }
            File out = new File(dir, "glass_" + System.currentTimeMillis() + ".jpg");
            try (FileOutputStream fos = new FileOutputStream(out)) {
                fos.write(bytes, 0, len);
            }
            Uri uri = ApkFileProvider.glassPhotoUri(out);
            if (uiListener != null) {
                mainHandler.post(() -> uiListener.onPhotoReceived(uri));
            }
            return true;
        } catch (Exception e) {
            notifyStatus("글래스 사진 저장 실패: " + e.getMessage());
            return false;
        }
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) {
            sb.append(String.format("%02X ", b));
        }
        return sb.toString().trim();
    }

    private String formatProperties(int props) {
        StringBuilder sb = new StringBuilder();
        if ((props & BluetoothGattCharacteristic.PROPERTY_READ) != 0) sb.append("R ");
        if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE) != 0) sb.append("W ");
        if ((props & BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE) != 0) sb.append("WNR ");
        if ((props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0) sb.append("N ");
        if ((props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0) sb.append("I ");
        return sb.toString().trim();
    }

    @SuppressLint("MissingPermission")
    private String safeName(BluetoothDevice device) {
        String name = null;
        try {
            name = device.getName();
        } catch (Exception ignored) {
        }
        return (name == null || name.trim().isEmpty()) ? "Unknown Device" : name;
    }

    private void notifyStatus(String text) {
        if (uiListener != null) {
            mainHandler.post(() -> uiListener.onConnectionState(text));
        }
    }
}
