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

import com.way2789.aiglass.core.HeyCyanProtocol;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * v1.6: BLE 글래스 트랜스포트 + M88 (HeyCyan / Oudmon) 전용 프로토콜 연동.
 *
 * <p>연결 우선순위: de5bf728 Serial Port (de5bf72a write / de5bf729 notify)
 * → 6e40fff0 Nordic UART (6e400002 / 6e400003) → 7905fff0 QCSDK (7905fff1 / 7905fff2).
 * 0xBC 프레이밍, CRC16/MODBUS, SYNC_TIME/BATTERY/DEVICE_INFO/MEDIA_COUNT 자동 핸드셰이크,
 * 주기적 HEARTBEAT, 0xFD JPEG 썸네일 수신 → 기존 onPhotoReceived(Uri) 자동 Gemini 파이프라인.
 */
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

        /** v1.6: M88 배터리 응답 (0x42). */
        default void onBatteryStatus(int level, boolean charging) {}

        /** v1.6: M88 펌웨어/하드웨어 정보 응답 (0x43). */
        default void onDeviceInfo(String deviceInfo) {}

        /** v1.6: M88 미디어 개수 응답 (0x41 dataType 4). */
        default void onMediaCount(int images, int videos, int records) {}

        /** v1.6: 글래스 마이크 오디오 스트림 프레임 수신 훅 (0x59 GPT_UPLOAD). */
        default void onAudioStreamFrame(int payloadLength, long totalFrames) {}
    }

    private static final long SCAN_TIMEOUT_MS = 10_000L;
    private static final long HEARTBEAT_INTERVAL_MS = 15_000L;
    private static final long WRITE_QUEUE_DELAY_MS = 45L;
    private static final UUID CCCD_UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb");

    private static final UUID HEYCYAN_SERVICE_UUID = UUID.fromString(HeyCyanProtocol.SERVICE_SERIAL);
    private static final UUID HEYCYAN_WRITE_UUID = UUID.fromString(HeyCyanProtocol.CHAR_WRITE_SERIAL);
    private static final UUID HEYCYAN_NOTIFY_UUID = UUID.fromString(HeyCyanProtocol.CHAR_NOTIFY_SERIAL);

    private static final UUID NUS_SERVICE_UUID = UUID.fromString(HeyCyanProtocol.SERVICE_NUS);
    private static final UUID NUS_WRITE_UUID = UUID.fromString(HeyCyanProtocol.CHAR_WRITE_NUS);
    private static final UUID NUS_NOTIFY_UUID = UUID.fromString(HeyCyanProtocol.CHAR_NOTIFY_NUS);

    private static final UUID QCSDK_SERVICE_UUID = UUID.fromString(HeyCyanProtocol.SERVICE_QCSDK);
    private static final UUID QCSDK_WRITE_UUID = UUID.fromString(HeyCyanProtocol.CHAR_WRITE_QCSDK);
    private static final UUID QCSDK_NOTIFY_UUID = UUID.fromString(HeyCyanProtocol.CHAR_NOTIFY_QCSDK);

    // v1.3 BLE photo receive hook (legacy generic glasses).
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

    // v1.6: M88 / HeyCyan state (main thread only)
    private boolean connected = false;
    private String connectedDeviceName = "";
    private boolean m88Device = false;
    private boolean heyCyanActive = false;
    private boolean handshakeSent = false;
    private int mtu = 23;
    private BluetoothGattCharacteristic heyCyanWriteChar;
    private BluetoothGattCharacteristic heyCyanNotifyChar;
    private String heyCyanChannelLabel = "";
    private int lastBatteryLevel = -1;
    private boolean lastCharging = false;
    private String deviceInfoText = "";
    private int lastMediaImages = -1;
    private int lastMediaVideos = -1;
    private int lastMediaRecords = -1;
    private long audioFrameCount = 0;
    private final HeyCyanProtocol.PacketAssembler packetAssembler = new HeyCyanProtocol.PacketAssembler();
    private final HeyCyanProtocol.ThumbnailAssembler thumbnailAssembler = new HeyCyanProtocol.ThumbnailAssembler();
    private final ArrayDeque<byte[]> pendingWrites = new ArrayDeque<>();
    private boolean writePumpRunning = false;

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
        return "BLE Glasses Transport (M88/HeyCyan)";
    }

    @Override
    public void connect() {
        startScan();
    }

    @SuppressLint("MissingPermission")
    @Override
    public void disconnect() {
        stopScan();
        resetConnectionState();
        if (currentGatt != null) {
            try {
                currentGatt.disconnect();
            } catch (Exception ignored) {
            }
            try {
                currentGatt.close();
            } catch (Exception ignored) {
            }
            currentGatt = null;
        }
        notifyStatus("연결 해제됨");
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
        notifyStatus("BLE 주변 기기 스캔 중 (10초)... M88 기기를 우선 표시합니다");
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
        resetConnectionState();
        if (currentGatt != null) {
            try {
                currentGatt.disconnect();
            } catch (Exception ignored) {
            }
            try {
                currentGatt.close();
            } catch (Exception ignored) {
            }
            currentGatt = null;
        }
        String name = safeName(device);
        m88Device = HeyCyanProtocol.isM88DeviceName(name);
        notifyStatus(name + " 연결 및 GATT 조회 중...");
        currentGatt = device.connectGatt(context, false, gattCallback);
    }

    // ------------------------------------------------------------------ public state accessors (v1.6)

    public boolean isConnected() {
        return connected && currentGatt != null;
    }

    public boolean isM88Device() {
        return m88Device;
    }

    /** M88 이름으로 연결됐거나 HeyCyan 계열 채널이 잡혔을 때 true. */
    public boolean isM88Connected() {
        return isConnected() && (m88Device || heyCyanActive);
    }

    public boolean isHeyCyanActive() {
        return heyCyanActive;
    }

    public String getConnectedDeviceName() {
        return connectedDeviceName;
    }

    public String getHeyCyanChannelLabel() {
        return heyCyanChannelLabel;
    }

    public int getLastBatteryLevel() {
        return lastBatteryLevel;
    }

    public boolean isCharging() {
        return lastCharging;
    }

    public String getDeviceInfoText() {
        return deviceInfoText;
    }

    public int getLastMediaImages() {
        return lastMediaImages;
    }

    public int getLastMediaVideos() {
        return lastMediaVideos;
    }

    public int getLastMediaRecords() {
        return lastMediaRecords;
    }

    public long getAudioFrameCount() {
        return audioFrameCount;
    }

    public String getMediaSummary() {
        if (lastMediaImages < 0 && lastMediaVideos < 0 && lastMediaRecords < 0) return "";
        int img = Math.max(0, lastMediaImages);
        int vid = Math.max(0, lastMediaVideos);
        int rec = Math.max(0, lastMediaRecords);
        return "사진 " + img + " · 영상 " + vid + " · 녹음 " + rec;
    }

    // ------------------------------------------------------------------ M88 command senders (v1.6)

    public boolean sendTakePhoto() {
        return sendHeyCyanPacket(HeyCyanProtocol.takePhoto(), "사진 촬영");
    }

    public boolean sendTakeAiPhoto() {
        return sendHeyCyanPacket(HeyCyanProtocol.takeAiPhoto(), "AI 사진 촬영");
    }

    public boolean sendStartVideo() {
        return sendHeyCyanPacket(HeyCyanProtocol.startVideo(), "녹화 시작");
    }

    public boolean sendStopVideo() {
        return sendHeyCyanPacket(HeyCyanProtocol.stopVideo(), "녹화 중지");
    }

    public boolean sendStartAudio() {
        return sendHeyCyanPacket(HeyCyanProtocol.startAudio(), "녹음 시작");
    }

    public boolean sendStopAudio() {
        return sendHeyCyanPacket(HeyCyanProtocol.stopAudio(), "녹음 중지");
    }

    public boolean sendStartSpeech() {
        return sendHeyCyanPacket(HeyCyanProtocol.startSpeech(), "음성 인식 시작");
    }

    public boolean sendStopSpeech() {
        return sendHeyCyanPacket(HeyCyanProtocol.stopSpeech(), "음성 인식 중지");
    }

    public boolean sendStartTranslate() {
        return sendHeyCyanPacket(HeyCyanProtocol.startTranslate(), "번역 모드 시작");
    }

    public boolean sendStopTranslate() {
        return sendHeyCyanPacket(HeyCyanProtocol.stopTranslate(), "번역 모드 중지");
    }

    public boolean sendFindDevice() {
        return sendHeyCyanPacket(HeyCyanProtocol.findDevice(), "기기 찾기(비프)");
    }

    public boolean sendRequestThumbnail() {
        return sendHeyCyanPacket(HeyCyanProtocol.requestThumbnail(), "썸네일 요청");
    }

    public boolean sendSyncTime() {
        return sendHeyCyanPacket(HeyCyanProtocol.syncTime(), "시간 동기화");
    }

    public boolean sendHeartbeat() {
        return sendHeyCyanPacket(HeyCyanProtocol.heartbeat(), null);
    }

    public boolean queryBattery() {
        return sendHeyCyanPacket(HeyCyanProtocol.queryBattery(), "배터리 조회");
    }

    public boolean queryDeviceInfo() {
        return sendHeyCyanPacket(HeyCyanProtocol.queryDeviceInfo(), "기기 정보 조회");
    }

    public boolean queryMediaCount() {
        return sendHeyCyanPacket(HeyCyanProtocol.queryMediaCount(), "미디어 개수 조회");
    }

    // ------------------------------------------------------------------ GATT helpers (legacy public API)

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
        return writeToChar(currentGatt, ch, payload, withResponse);
    }

    @SuppressLint("MissingPermission")
    private boolean writeToChar(BluetoothGatt gatt, BluetoothGattCharacteristic ch, byte[] payload, boolean withResponse) {
        if (gatt == null || ch == null || payload == null) return false;
        int writeType = withResponse
                ? BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                : BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE;

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            int res = gatt.writeCharacteristic(ch, payload, writeType);
            return res == BluetoothGatt.GATT_SUCCESS;
        } else {
            ch.setWriteType(writeType);
            ch.setValue(payload);
            return gatt.writeCharacteristic(ch);
        }
    }

    // ------------------------------------------------------------------ scan

    private final ScanCallback scanCallback = new ScanCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onScanResult(int callbackType, ScanResult result) {
            BluetoothDevice device = result.getDevice();
            if (device == null) return;
            String addr = device.getAddress();
            if (discoveredDevices.containsKey(addr)) return;

            discoveredDevices.put(addr, device);
            String name = safeName(device);
            if ("Unknown Device".equals(name) && result.getScanRecord() != null) {
                String advName = result.getScanRecord().getDeviceName();
                if (advName != null && !advName.trim().isEmpty()) name = advName.trim();
            }
            boolean isM88 = HeyCyanProtocol.isM88DeviceName(name);
            String label = (isM88 ? "[M88 추천] " : "") + name + " (" + addr + ")  RSSI " + result.getRssi();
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

    // ------------------------------------------------------------------ GATT callback

    private final BluetoothGattCallback gattCallback = new BluetoothGattCallback() {
        @SuppressLint("MissingPermission")
        @Override
        public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            mainHandler.post(() -> handleConnectionStateChange(gatt, status, newState));
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt gatt, int status) {
            mainHandler.post(() -> handleServicesDiscovered(gatt, status));
        }

        @Override
        public void onMtuChanged(BluetoothGatt gatt, int newMtu, int status) {
            if (status == BluetoothGatt.GATT_SUCCESS && newMtu > 23) {
                mtu = newMtu;
            }
        }

        @Override
        public void onDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
            mainHandler.post(() -> handleDescriptorWrite(gatt, descriptor, status));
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

    @SuppressLint("MissingPermission")
    private void handleConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
        if (newState == BluetoothProfile.STATE_CONNECTED) {
            connected = true;
            connectedDeviceName = safeName(gatt.getDevice());
            if (HeyCyanProtocol.isM88DeviceName(connectedDeviceName)) m88Device = true;
            notifyStatus("연결됨: " + connectedDeviceName + " · GATT 서비스 검색 중...");
            try {
                gatt.requestMtu(247);
            } catch (Exception ignored) {
            }
            gatt.discoverServices();
        } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
            connected = false;
            heyCyanActive = false;
            handshakeSent = false;
            heyCyanWriteChar = null;
            heyCyanNotifyChar = null;
            stopHeartbeat();
            pendingWrites.clear();
            writePumpRunning = false;
            mainHandler.removeCallbacks(writePumpRunnable);
            packetAssembler.reset();
            thumbnailAssembler.reset();
            notifyStatus("연결 해제됨 (status=" + status + ")");
        }
    }

    @SuppressLint("MissingPermission")
    private void handleServicesDiscovered(BluetoothGatt gatt, int status) {
        if (status != BluetoothGatt.GATT_SUCCESS) {
            notifyStatus("GATT 서비스 검색 실패 (status=" + status + ")");
            return;
        }
        if (HeyCyanProtocol.isM88DeviceName(safeName(gatt.getDevice()))) m88Device = true;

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

        // v1.6: HeyCyan / M88 채널 선택 (de5bf728 우선 → 6e40fff0 → 7905fff0 폴백)
        selectHeyCyanChannel(gatt);
        if (heyCyanActive) {
            report.append("\n[HEYCYAN] 채널 선택: ").append(heyCyanChannelLabel);
            if (m88Device) report.append(" · M88 감지");
            report.append("\n");
        } else {
            report.append("\n[HEYCYAN] 호환 채널 없음 (일반 BLE 모드)\n");
        }

        final String finalText = report.toString();
        notifyStatus("GATT UUID 조회 완료" + (heyCyanActive ? " · " + heyCyanChannelLabel : ""));
        if (uiListener != null) {
            uiListener.onGattDumpReady(finalText);
        }

        if (heyCyanActive && heyCyanNotifyChar != null) {
            boolean subscribed = enableNotification(gatt, heyCyanNotifyChar);
            if (!subscribed) {
                // CCCD 가 없거나 구독 호출이 바로 거부된 경우에도 잠시 뒤 핸드셰이크를 시도한다.
                mainHandler.postDelayed(() -> onHeyCyanChannelReady(gatt), 350);
            }
        }
    }

    private void selectHeyCyanChannel(BluetoothGatt gatt) {
        heyCyanWriteChar = null;
        heyCyanNotifyChar = null;
        heyCyanActive = false;
        heyCyanChannelLabel = "";
        if (gatt == null) return;

        BluetoothGattCharacteristic write = null;
        BluetoothGattCharacteristic notify = null;
        String label = "";

        BluetoothGattService serial = gatt.getService(HEYCYAN_SERVICE_UUID);
        if (serial != null) {
            write = serial.getCharacteristic(HEYCYAN_WRITE_UUID);
            notify = serial.getCharacteristic(HEYCYAN_NOTIFY_UUID);
            label = "de5bf728 Serial Port (M88 주 채널)";
        }
        if (write == null || notify == null) {
            write = null;
            notify = null;
            BluetoothGattService nus = gatt.getService(NUS_SERVICE_UUID);
            if (nus != null) {
                write = nus.getCharacteristic(NUS_WRITE_UUID);
                notify = nus.getCharacteristic(NUS_NOTIFY_UUID);
                label = "6e40fff0 Nordic UART (폴백)";
            }
        }
        if (write == null || notify == null) {
            write = null;
            notify = null;
            BluetoothGattService qcsdk = gatt.getService(QCSDK_SERVICE_UUID);
            if (qcsdk != null) {
                write = qcsdk.getCharacteristic(QCSDK_WRITE_UUID);
                notify = qcsdk.getCharacteristic(QCSDK_NOTIFY_UUID);
                label = "7905fff0 QCSDK (폴백)";
            }
        }
        if (write != null && notify != null) {
            heyCyanWriteChar = write;
            heyCyanNotifyChar = notify;
            heyCyanChannelLabel = label;
            heyCyanActive = true;
        }
    }

    @SuppressLint("MissingPermission")
    private boolean enableNotification(BluetoothGatt gatt, BluetoothGattCharacteristic ch) {
        if (gatt == null || ch == null) return false;
        int props = ch.getProperties();
        boolean isNotify = (props & BluetoothGattCharacteristic.PROPERTY_NOTIFY) != 0;
        boolean isIndicate = (props & BluetoothGattCharacteristic.PROPERTY_INDICATE) != 0;
        if (!isNotify && !isIndicate) return false;

        gatt.setCharacteristicNotification(ch, true);
        BluetoothGattDescriptor descriptor = ch.getDescriptor(CCCD_UUID);
        if (descriptor == null) return false;

        byte[] value = isNotify
                ? BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                : BluetoothGattDescriptor.ENABLE_INDICATION_VALUE;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return gatt.writeDescriptor(descriptor, value) == BluetoothGatt.GATT_SUCCESS;
        } else {
            descriptor.setValue(value);
            return gatt.writeDescriptor(descriptor);
        }
    }

    private void handleDescriptorWrite(BluetoothGatt gatt, BluetoothGattDescriptor descriptor, int status) {
        if (!heyCyanActive || descriptor == null || heyCyanNotifyChar == null) return;
        try {
            if (!heyCyanNotifyChar.getUuid().equals(descriptor.getCharacteristic().getUuid())) return;
        } catch (Exception ignored) {
            return;
        }
        if (status == BluetoothGatt.GATT_SUCCESS) {
            onHeyCyanChannelReady(gatt);
        } else {
            notifyStatus("M88 알림 구독 실패 (status=" + status + ") · 재시도");
            mainHandler.postDelayed(() -> onHeyCyanChannelReady(gatt), 350);
        }
    }

    /** 알림 채널이 준비되면 SYNC_TIME · BATTERY · DEVICE_INFO · MEDIA_COUNT 를 자동 전송하고 하트비트를 시작한다. */
    private void onHeyCyanChannelReady(BluetoothGatt gatt) {
        if (gatt == null || !heyCyanActive || !connected || handshakeSent) return;
        if (currentGatt != gatt) return;
        handshakeSent = true;
        String label = m88Device ? "M88 (HeyCyan)" : "HeyCyan 호환 글래스";
        notifyStatus("연결됨: " + label + " · " + heyCyanChannelLabel + " 채널 준비됨");

        enqueueWrite(HeyCyanProtocol.syncTime());
        enqueueWrite(HeyCyanProtocol.queryBattery());
        enqueueWrite(HeyCyanProtocol.queryDeviceInfo());
        enqueueWrite(HeyCyanProtocol.queryMediaCount());
        startHeartbeat();
    }

    // ------------------------------------------------------------------ heartbeat / write queue

    private final Runnable heartbeatRunnable = new Runnable() {
        @Override
        public void run() {
            if (connected && heyCyanActive && currentGatt != null && heyCyanWriteChar != null) {
                enqueueWrite(HeyCyanProtocol.heartbeat());
                mainHandler.postDelayed(this, HEARTBEAT_INTERVAL_MS);
            }
        }
    };

    private void startHeartbeat() {
        mainHandler.removeCallbacks(heartbeatRunnable);
        mainHandler.postDelayed(heartbeatRunnable, HEARTBEAT_INTERVAL_MS);
    }

    private void stopHeartbeat() {
        mainHandler.removeCallbacks(heartbeatRunnable);
    }

    private int currentChunkSize() {
        int size = Math.max(20, mtu - 3);
        return Math.min(size, HeyCyanProtocol.MAX_WRITE_CHUNK);
    }

    /** 0xBC 패킷을 MTU/244B 기준으로 청크 분할해 순차 전송 큐에 넣는다 (WRITE_NO_RESPONSE). */
    private void enqueueWrite(byte[] packet) {
        if (packet == null || packet.length == 0) return;
        int chunkSize = currentChunkSize();
        for (int off = 0; off < packet.length; off += chunkSize) {
            int len = Math.min(chunkSize, packet.length - off);
            pendingWrites.add(Arrays.copyOfRange(packet, off, off + len));
        }
        if (!writePumpRunning) {
            writePumpRunning = true;
            mainHandler.postDelayed(writePumpRunnable, 0);
        }
    }

    private final Runnable writePumpRunnable = new Runnable() {
        @Override
        public void run() {
            if (currentGatt == null || heyCyanWriteChar == null || !connected) {
                pendingWrites.clear();
                writePumpRunning = false;
                return;
            }
            byte[] chunk = pendingWrites.poll();
            if (chunk != null) {
                writeToChar(currentGatt, heyCyanWriteChar, chunk, false);
            }
            if (!pendingWrites.isEmpty()) {
                mainHandler.postDelayed(this, WRITE_QUEUE_DELAY_MS);
            } else {
                writePumpRunning = false;
            }
        }
    };

    private boolean sendHeyCyanPacket(byte[] packet, String actionLabel) {
        if (currentGatt == null || !connected || !heyCyanActive || heyCyanWriteChar == null) {
            notifyStatus("M88(HeyCyan) 글래스가 연결되지 않았습니다.");
            return false;
        }
        enqueueWrite(packet);
        if (actionLabel != null && !actionLabel.isEmpty()) {
            notifyStatus("M88 " + actionLabel + " 전송");
        }
        return true;
    }

    private void resetConnectionState() {
        stopHeartbeat();
        mainHandler.removeCallbacks(writePumpRunnable);
        pendingWrites.clear();
        writePumpRunning = false;
        connected = false;
        connectedDeviceName = "";
        m88Device = false;
        heyCyanActive = false;
        handshakeSent = false;
        mtu = 23;
        heyCyanWriteChar = null;
        heyCyanNotifyChar = null;
        heyCyanChannelLabel = "";
        lastBatteryLevel = -1;
        lastCharging = false;
        deviceInfoText = "";
        lastMediaImages = -1;
        lastMediaVideos = -1;
        lastMediaRecords = -1;
        audioFrameCount = 0;
        packetAssembler.reset();
        thumbnailAssembler.reset();
    }

    // ------------------------------------------------------------------ notifications

    private void emitNotify(String uuid, byte[] data) {
        if (data == null || data.length == 0) return;
        final String notifyUuid = uuid;
        final byte[] copy = data.clone();
        mainHandler.post(() -> handleNotifyOnMain(notifyUuid, copy));
    }

    private void handleNotifyOnMain(String uuid, byte[] data) {
        // v1.6: HeyCyan 채널이면 0xBC 스트림 재조립 → 패킷별 처리
        if (heyCyanActive && heyCyanNotifyChar != null
                && heyCyanNotifyChar.getUuid().toString().equalsIgnoreCase(uuid)) {
            List<HeyCyanProtocol.Packet> packets = packetAssembler.feed(data);
            for (HeyCyanProtocol.Packet packet : packets) {
                handleHeyCyanPacket(packet);
            }
            return;
        }
        // v1.3: BLE image packets go to the photo pipeline instead of the hex log.
        if (handlePhotoPacket(data)) return;
        if (uiListener != null) {
            uiListener.onNotificationReceived(uuid, bytesToHex(data));
        }
    }

    private void handleHeyCyanPacket(HeyCyanProtocol.Packet packet) {
        if (packet == null) return;
        switch (packet.cmdId) {
            case HeyCyanProtocol.CMD_BATTERY: {
                HeyCyanProtocol.BatteryStatus battery = HeyCyanProtocol.parseBattery(packet.payload);
                if (battery != null) {
                    lastBatteryLevel = battery.level;
                    lastCharging = battery.charging;
                    if (uiListener != null) uiListener.onBatteryStatus(battery.level, battery.charging);
                    notifyStatus("M88 배터리 " + battery.summary());
                } else {
                    notifyRawPacket(packet);
                }
                break;
            }
            case HeyCyanProtocol.CMD_DEVICE_INFO: {
                deviceInfoText = HeyCyanProtocol.parseDeviceInfo(packet.payload);
                if (uiListener != null) uiListener.onDeviceInfo(deviceInfoText);
                notifyStatus("M88 펌웨어 정보 수신");
                break;
            }
            case HeyCyanProtocol.CMD_GLASSES_CONTROL: {
                int b0 = packet.payload.length > 0 ? (packet.payload[0] & 0xFF) : -1;
                int b1 = packet.payload.length > 1 ? (packet.payload[1] & 0xFF) : -1;
                if (b0 == 0x02 && b1 == 0x04) {
                    HeyCyanProtocol.MediaCount mc = HeyCyanProtocol.parseMediaCount(packet.payload);
                    if (mc != null) {
                        lastMediaImages = mc.images;
                        lastMediaVideos = mc.videos;
                        lastMediaRecords = mc.records;
                        if (uiListener != null) uiListener.onMediaCount(mc.images, mc.videos, mc.records);
                        notifyStatus("M88 미디어 " + mc.summary());
                    }
                } else if (b0 == 0x02 && b1 == 0x01 && packet.payload.length >= 4) {
                    int workType = packet.payload[2] & 0xFF;
                    int errorCode = packet.payload[3] & 0xFF;
                    notifyStatus("M88 제어 응답 (모드 " + workType + ", 코드 " + errorCode + ")");
                } else {
                    notifyRawPacket(packet);
                }
                break;
            }
            case HeyCyanProtocol.CMD_PICTURE_THUMBNAILS: {
                byte[] jpeg = thumbnailAssembler.feed(packet.payload);
                if (jpeg != null) {
                    notifyStatus("M88 AI 사진 썸네일 수신 (" + jpeg.length + "B) → 자동 분석");
                    saveAssembledPhoto(jpeg, jpeg.length);
                }
                break;
            }
            case HeyCyanProtocol.CMD_GPT_UPLOAD: {
                audioFrameCount++;
                if (uiListener != null) uiListener.onAudioStreamFrame(packet.payload.length, audioFrameCount);
                break;
            }
            case HeyCyanProtocol.CMD_DATA_REPORTING: {
                if (HeyCyanProtocol.isAiPhotoCapturedEvent(packet.payload)) {
                    notifyStatus("M88 AI 사진 촬영 완료 → 썸네일 요청");
                    enqueueWrite(HeyCyanProtocol.requestThumbnail());
                } else if (HeyCyanProtocol.isMicStartedEvent(packet.payload)) {
                    notifyStatus("M88 마이크 스트림 시작");
                } else {
                    notifyRawPacket(packet);
                }
                break;
            }
            default:
                notifyRawPacket(packet);
        }
    }

    private void notifyRawPacket(HeyCyanProtocol.Packet packet) {
        if (uiListener != null) {
            uiListener.onNotificationReceived(
                    "cmd " + packet.cmdHex() + " (" + HeyCyanProtocol.cmdName(packet.cmdId) + ")",
                    packet.payloadHex());
        }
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
                uiListener.onPhotoReceived(uri);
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
