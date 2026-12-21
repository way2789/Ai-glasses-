package com.way2789.aiglass.core;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * v1.6: M88 AI 스마트 글래스 (HeyCyan / Oudmon 플랫폼) BLE 프로토콜 (순수 Java, 호스트 JVM 테스트 가능).
 *
 * <p>프레이밍 (Large Data Serial Port, service de5bf728-...):
 * <pre>
 *   [0]    0xBC  Magic
 *   [1]    cmdId (uint8)
 *   [2..3] payloadLength (uint16 little-endian)
 *   [4..5] CRC16/MODBUS(payload) (uint16 little-endian; payload 가 비면 0xFF 0xFF)
 *   [6..]  payload
 * </pre>
 * CRC16/MODBUS: 초기값 0xFFFF, reflected polynomial 0xA001, payload 바이트에만 계산.
 */
public final class HeyCyanProtocol {

    private HeyCyanProtocol() {
    }

    // ------------------------------------------------------------------ BLE UUID

    /** HeyCyan / Oudmon Large Data Serial Port (M88 주 채널). */
    public static final String SERVICE_SERIAL = "de5bf728-d711-4e47-af26-65e3012a5dc7";
    public static final String CHAR_WRITE_SERIAL = "de5bf72a-d711-4e47-af26-65e3012a5dc7";
    public static final String CHAR_NOTIFY_SERIAL = "de5bf729-d711-4e47-af26-65e3012a5dc7";

    /** Nordic UART (QCSDK 폴백 1). */
    public static final String SERVICE_NUS = "6e40fff0-b5a3-f393-e0a9-e50e24dcca9e";
    public static final String CHAR_WRITE_NUS = "6e400002-b5a3-f393-e0a9-e50e24dcca9e";
    public static final String CHAR_NOTIFY_NUS = "6e400003-b5a3-f393-e0a9-e50e24dcca9e";

    /** Primary QCSDK (폴백 2). */
    public static final String SERVICE_QCSDK = "7905fff0-b5ce-4e99-a40f-4b1e122d00d0";
    public static final String CHAR_WRITE_QCSDK = "7905fff1-b5ce-4e99-a40f-4b1e122d00d0";
    public static final String CHAR_NOTIFY_QCSDK = "7905fff2-b5ce-4e99-a40f-4b1e122d00d0";
    public static final String CHAR_DATA_QCSDK = "7905fff3-b5ce-4e99-a40f-4b1e122d00d0";

    // ------------------------------------------------------------------ Command IDs

    public static final int CMD_SYNC_TIME = 0x40;
    public static final int CMD_GLASSES_CONTROL = 0x41;
    public static final int CMD_BATTERY = 0x42;
    public static final int CMD_DEVICE_INFO = 0x43;
    public static final int CMD_HEARTBEAT = 0x45;
    public static final int CMD_GPT_UPLOAD = 0x59;
    public static final int CMD_DATA_REPORTING = 0x73;
    public static final int CMD_PICTURE_THUMBNAILS = 0xFD;

    /** GLASSES_CONTROL (0x41) 모드 값. */
    public static final int MODE_PHOTO = 0x01;
    public static final int MODE_VIDEO_START = 0x02;
    public static final int MODE_VIDEO_STOP = 0x03;
    public static final int MODE_AI_PHOTO = 0x06;
    public static final int MODE_SPEECH_START = 0x07;
    public static final int MODE_AUDIO_START = 0x08;
    public static final int MODE_SPEECH_STOP = 0x0B;
    public static final int MODE_AUDIO_STOP = 0x0C;
    public static final int MODE_FIND_DEVICE = 0x0D;
    public static final int MODE_TRANSLATE_START = 0x12;
    public static final int MODE_TRANSLATE_STOP = 0x13;

    public static final int MAGIC = 0xBC;
    public static final int HEADER_SIZE = 6;
    /** 244B 이상 패킷은 이 크기 이하 청크로 나눠 WRITE_NO_RESPONSE 로 보낸다. */
    public static final int MAX_WRITE_CHUNK = 244;
    public static final int MAX_PAYLOAD = 0xFFFF;
    public static final int MAX_THUMBNAIL_BYTES = 4 * 1024 * 1024;

    // ------------------------------------------------------------------ Packet

    /** 해석된 0xBC 패킷 하나. */
    public static final class Packet {
        public final int cmdId;
        public final byte[] payload;

        public Packet(int cmdId, byte[] payload) {
            this.cmdId = cmdId & 0xFF;
            this.payload = payload == null ? new byte[0] : payload;
        }

        public String cmdHex() {
            return String.format(Locale.ROOT, "0x%02X", cmdId);
        }

        public String payloadHex() {
            return toHex(payload);
        }
    }

    // ------------------------------------------------------------------ CRC16 / MODBUS

    public static int crc16Modbus(byte[] data) {
        if (data == null) return 0xFFFF;
        return crc16Modbus(data, 0, data.length);
    }

    /** CRC-16/MODBUS: init 0xFFFF, reflected polynomial 0xA001, data[offset..offset+length). */
    public static int crc16Modbus(byte[] data, int offset, int length) {
        int crc = 0xFFFF;
        if (data == null) return crc;
        int end = Math.min(data.length, offset + length);
        for (int i = Math.max(0, offset); i < end; i++) {
            crc ^= (data[i] & 0xFF);
            for (int bit = 0; bit < 8; bit++) {
                if ((crc & 1) != 0) {
                    crc = (crc >> 1) ^ 0xA001;
                } else {
                    crc >>= 1;
                }
            }
        }
        return crc & 0xFFFF;
    }

    // ------------------------------------------------------------------ Encode / Decode

    /** 0xBC 프레임으로 인코딩한다. payload 가 비어 있으면 CRC 자리는 0xFF 0xFF. */
    public static byte[] encodePacket(int cmdId, byte... payload) {
        byte[] p = payload == null ? new byte[0] : payload;
        int len = p.length;
        byte[] out = new byte[HEADER_SIZE + len];
        out[0] = (byte) MAGIC;
        out[1] = (byte) (cmdId & 0xFF);
        out[2] = (byte) (len & 0xFF);
        out[3] = (byte) ((len >> 8) & 0xFF);
        int crc = (len == 0) ? 0xFFFF : crc16Modbus(p);
        out[4] = (byte) (crc & 0xFF);
        out[5] = (byte) ((crc >> 8) & 0xFF);
        if (len > 0) System.arraycopy(p, 0, out, HEADER_SIZE, len);
        return out;
    }

    /**
     * 완성된 0xBC 패킷 하나를 해석한다. 길이가 모자라거나 매직·CRC가 맞지 않으면 null.
     */
    public static Packet decodePacket(byte[] raw) {
        if (raw == null || raw.length < HEADER_SIZE) return null;
        if ((raw[0] & 0xFF) != MAGIC) return null;
        int cmdId = raw[1] & 0xFF;
        int len = (raw[2] & 0xFF) | ((raw[3] & 0xFF) << 8);
        if (raw.length < HEADER_SIZE + len) return null;
        int crcWire = (raw[4] & 0xFF) | ((raw[5] & 0xFF) << 8);
        byte[] payload = Arrays.copyOfRange(raw, HEADER_SIZE, HEADER_SIZE + len);
        if (!isCrcValid(payload, crcWire)) return null;
        return new Packet(cmdId, payload);
    }

    /** 빈 payload 는 0xFF 0xFF (=0xFFFF) 를 정상으로 보고, 0x0000 도 허용한다. */
    public static boolean isCrcValid(byte[] payload, int crcWire) {
        int len = payload == null ? 0 : payload.length;
        if (len == 0) return crcWire == 0xFFFF || crcWire == 0x0000;
        return crcWire == crc16Modbus(payload);
    }

    /** 프로토콜에 알려진 Command ID 인지 (스트림 재동기화 시 가짜 0xBC 를 거르는 데 사용). */
    public static boolean isKnownCmdId(int cmdId) {
        switch (cmdId & 0xFF) {
            case 0x2E:
            case 0x40:
            case 0x41:
            case 0x42:
            case 0x43:
            case 0x44:
            case 0x45:
            case 0x46:
            case 0x47:
            case 0x48:
            case 0x49:
            case 0x51:
            case 0x52:
            case 0x59:
            case 0x71:
            case 0x72:
            case 0x73:
            case 0xFC:
            case 0xFD:
                return true;
            default:
                return false;
        }
    }

    public static String cmdName(int cmdId) {
        switch (cmdId & 0xFF) {
            case 0x40: return "SYNC_TIME";
            case 0x41: return "GLASSES_CONTROL";
            case 0x42: return "BATTERY";
            case 0x43: return "DEVICE_INFO";
            case 0x45: return "HEARTBEAT";
            case 0x59: return "GPT_UPLOAD";
            case 0x73: return "DATA_REPORTING";
            case 0xFD: return "PICTURE_THUMBNAILS";
            default: return "CMD_" + String.format(Locale.ROOT, "%02X", cmdId & 0xFF);
        }
    }

    /**
     * BLE notify 청크를 이어 붙여 완성된 패킷 목록을 내놓는다.
     * 0xBC 매직을 찾고, [2..3] 길이로 total = payloadLen + 6 을 계산해 그만큼 모이면 CRC 를 검증한다.
     * CRC 가 틀리면 그 0xBC 는 가짜 매직으로 보고 다음 바이트부터 다시 찾는다.
     */
    public static final class PacketAssembler {
        private byte[] buf = new byte[1024];
        private int size = 0;

        public void reset() {
            size = 0;
        }

        public int buffered() {
            return size;
        }

        public List<Packet> feed(byte[] chunk) {
            List<Packet> out = new ArrayList<>();
            if (chunk != null && chunk.length > 0) append(chunk, chunk.length);

            int consumed = 0;
            while (size - consumed >= 1) {
                if ((buf[consumed] & 0xFF) != MAGIC) {
                    int next = -1;
                    for (int i = consumed + 1; i < size; i++) {
                        if ((buf[i] & 0xFF) == MAGIC) {
                            next = i;
                            break;
                        }
                    }
                    if (next < 0) {
                        consumed = size;
                        break;
                    }
                    consumed = next;
                }
                int avail = size - consumed;
                if (avail < HEADER_SIZE) break;

                int cmdId = buf[consumed + 1] & 0xFF;
                if (!isKnownCmdId(cmdId)) {
                    // 가짜 매직일 가능성이 높다 → 다음 바이트부터 다시 찾는다.
                    consumed += 1;
                    continue;
                }
                int len = (buf[consumed + 2] & 0xFF) | ((buf[consumed + 3] & 0xFF) << 8);
                int total = HEADER_SIZE + len;
                if (avail < total) break;

                int crcWire = (buf[consumed + 4] & 0xFF) | ((buf[consumed + 5] & 0xFF) << 8);
                byte[] payload = Arrays.copyOfRange(buf, consumed + HEADER_SIZE, consumed + total);
                if (isCrcValid(payload, crcWire)) {
                    out.add(new Packet(cmdId, payload));
                    consumed += total;
                } else {
                    consumed += 1;
                }
            }

            if (consumed > 0) {
                if (consumed >= size) {
                    size = 0;
                } else {
                    System.arraycopy(buf, consumed, buf, 0, size - consumed);
                    size -= consumed;
                }
            }
            return out;
        }

        private void append(byte[] chunk, int len) {
            if (size + len > buf.length) {
                int newCap = Math.max(buf.length * 2, size + len);
                if (newCap > MAX_PAYLOAD + HEADER_SIZE) newCap = MAX_PAYLOAD + HEADER_SIZE;
                if (newCap < size + len) {
                    // 한도를 넘는 쓰레기는 앞부분을 버린다.
                    int keep = Math.max(0, buf.length - len);
                    System.arraycopy(buf, size - keep, buf, 0, keep);
                    size = keep;
                }
                if (size + len > buf.length) {
                    buf = Arrays.copyOf(buf, Math.max(buf.length, size + len));
                }
            }
            System.arraycopy(chunk, 0, buf, size, len);
            size += len;
        }
    }

    // ------------------------------------------------------------------ Command builders

    private static byte[] control(int mode) {
        return new byte[]{0x02, 0x01, (byte) (mode & 0xFF)};
    }

    public static byte[] takePhoto() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_PHOTO));
    }

    public static byte[] startVideo() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_VIDEO_START));
    }

    public static byte[] stopVideo() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_VIDEO_STOP));
    }

    /** AI 사진 촬영 (+ BLE 0xFD 썸네일 전송). 촬영 완료는 0x73 DATA_REPORTING 이벤트로 온다. */
    public static byte[] takeAiPhoto() {
        return encodePacket(CMD_GLASSES_CONTROL, new byte[]{0x02, 0x01, (byte) MODE_AI_PHOTO, 0x02, 0x02, 0x02});
    }

    public static byte[] startSpeech() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_SPEECH_START));
    }

    public static byte[] stopSpeech() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_SPEECH_STOP));
    }

    public static byte[] startAudio() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_AUDIO_START));
    }

    public static byte[] stopAudio() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_AUDIO_STOP));
    }

    public static byte[] findDevice() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_FIND_DEVICE));
    }

    public static byte[] startTranslate() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_TRANSLATE_START));
    }

    public static byte[] stopTranslate() {
        return encodePacket(CMD_GLASSES_CONTROL, control(MODE_TRANSLATE_STOP));
    }

    /** 미디어 개수 조회: 0x41 (02 04) → 응답 [02, 04, img(2B), vid(2B), rec(2B)]. */
    public static byte[] queryMediaCount() {
        return encodePacket(CMD_GLASSES_CONTROL, new byte[]{0x02, 0x04});
    }

    public static byte[] queryBattery() {
        return encodePacket(CMD_BATTERY);
    }

    public static byte[] queryDeviceInfo() {
        return encodePacket(CMD_DEVICE_INFO);
    }

    public static byte[] syncTime(long epochSeconds) {
        return encodePacket(CMD_SYNC_TIME, le32(epochSeconds));
    }

    public static byte[] syncTime() {
        return syncTime(System.currentTimeMillis() / 1000L);
    }

    public static byte[] heartbeat() {
        return encodePacket(CMD_HEARTBEAT);
    }

    /** 빈 payload 0xFD: 글래스에 AI 사진 썸네일 전송을 요청한다. */
    public static byte[] requestThumbnail() {
        return encodePacket(CMD_PICTURE_THUMBNAILS);
    }

    private static byte[] le32(long value) {
        return new byte[]{
                (byte) (value & 0xFF),
                (byte) ((value >> 8) & 0xFF),
                (byte) ((value >> 16) & 0xFF),
                (byte) ((value >> 24) & 0xFF)
        };
    }

    // ------------------------------------------------------------------ Response parsers

    public static final class BatteryStatus {
        public final int level;
        public final boolean charging;

        public BatteryStatus(int level, boolean charging) {
            this.level = level;
            this.charging = charging;
        }

        public String summary() {
            return level + "%" + (charging ? " ⚡충전 중" : "");
        }
    }

    /** 0x42 BATTERY 응답: [level(0-100), charging(0/1)]. */
    public static BatteryStatus parseBattery(byte[] payload) {
        if (payload == null || payload.length < 1) return null;
        int level = payload[0] & 0xFF;
        if (level > 100) return null;
        boolean charging = payload.length >= 2 && (payload[1] & 0xFF) != 0;
        return new BatteryStatus(level, charging);
    }

    public static final class MediaCount {
        public final int images;
        public final int videos;
        public final int records;

        public MediaCount(int images, int videos, int records) {
            this.images = images;
            this.videos = videos;
            this.records = records;
        }

        public int total() {
            return images + videos + records;
        }

        public String summary() {
            return "사진 " + images + " · 영상 " + videos + " · 녹음 " + records;
        }
    }

    /**
     * 0x41 GLASSES_CONTROL 응답 중 dataType 4 (미디어 개수):
     * [02, 04, img(2B LE), vid(2B LE), rec(2B LE)]. 헤더 없는 6바이트 raw 도 허용.
     */
    public static MediaCount parseMediaCount(byte[] payload) {
        if (payload == null) return null;
        int offset = -1;
        if (payload.length >= 8 && (payload[0] & 0xFF) == 0x02 && (payload[1] & 0xFF) == 0x04) {
            offset = 2;
        } else if (payload.length >= 6) {
            offset = 0;
        }
        if (offset < 0 || payload.length < offset + 6) return null;
        int images = le16(payload, offset);
        int videos = le16(payload, offset + 2);
        int records = le16(payload, offset + 4);
        return new MediaCount(images, videos, records);
    }

    /** 0x43 DEVICE_INFO 응답: 펌웨어/하드웨어 버전 문자열들. */
    public static String parseDeviceInfo(byte[] payload) {
        if (payload == null || payload.length == 0) return "";
        int end = payload.length;
        while (end > 0 && payload[end - 1] == 0) end--;
        if (end <= 0) return "";
        return new String(payload, 0, end, StandardCharsets.UTF_8).trim();
    }

    /** 0x73 DATA_REPORTING: AI 사진 촬영 완료 이벤트 (02 00 0C ...). */
    public static boolean isAiPhotoCapturedEvent(byte[] payload) {
        return payload != null && payload.length >= 3
                && (payload[0] & 0xFF) == 0x02
                && (payload[1] & 0xFF) == 0x00
                && (payload[2] & 0xFF) == 0x0C;
    }

    /** 0x73 DATA_REPORTING: 마이크 스트림 시작 이벤트 (03 01). */
    public static boolean isMicStartedEvent(byte[] payload) {
        return payload != null && payload.length >= 2
                && (payload[0] & 0xFF) == 0x03
                && (payload[1] & 0xFF) == 0x01;
    }

    private static int le16(byte[] data, int offset) {
        return (data[offset] & 0xFF) | ((data[offset + 1] & 0xFF) << 8);
    }

    // ------------------------------------------------------------------ 0xFD JPEG thumbnail

    /**
     * 0xFD PICTURE_THUMBNAILS payload 를 이어 붙여 JPEG 를 완성한다.
     * payload 앞에는 5바이트 헤더가 붙는다: 예) 01 0C 00 00 00 FF D8 FF E0 ...
     * JPEG SOI(FF D8) 부터 EOI(FF D9) 까지만 추출해 완성본을 돌려준다. 아직 덜 왔으면 null.
     */
    public static final class ThumbnailAssembler {
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();

        public void reset() {
            buffer.reset();
        }

        public int buffered() {
            return buffer.size();
        }

        public byte[] feed(byte[] payload) {
            if (payload == null || payload.length == 0) return null;
            buffer.write(payload, 0, payload.length);
            byte[] all = buffer.toByteArray();

            int soi = indexOfSoi(all);
            if (soi < 0) {
                // SOI 가 아직 없다. 마지막 바이트가 0xFF 이면 D8 이 다음 청크에 걸쳐 있을 수 있으니 남긴다.
                if (all.length > MAX_THUMBNAIL_BYTES) buffer.reset();
                return null;
            }
            if (soi > 0) {
                byte[] trimmed = Arrays.copyOfRange(all, soi, all.length);
                buffer.reset();
                buffer.write(trimmed, 0, trimmed.length);
                all = trimmed;
            }
            int eoi = lastIndexOfEoi(all);
            if (eoi < 0) {
                if (all.length > MAX_THUMBNAIL_BYTES) buffer.reset();
                return null;
            }
            byte[] jpeg = Arrays.copyOfRange(all, 0, eoi + 2);
            buffer.reset();
            if (jpeg.length > MAX_THUMBNAIL_BYTES) return null;
            return jpeg;
        }

        private static int indexOfSoi(byte[] data) {
            for (int i = 0; i + 1 < data.length; i++) {
                if ((data[i] & 0xFF) == 0xFF && (data[i + 1] & 0xFF) == 0xD8) return i;
            }
            return -1;
        }

        private static int lastIndexOfEoi(byte[] data) {
            for (int i = data.length - 2; i >= 1; i--) {
                if ((data[i] & 0xFF) == 0xFF && (data[i + 1] & 0xFF) == 0xD9) return i;
            }
            return -1;
        }
    }

    // ------------------------------------------------------------------ M88 device name

    /**
     * 기기 이름이 M88 계열인지 판별한다: M88, M88_..., M88 Pro, M88Pro (대소문자 무시).
     * M88X, XM88, M880 처럼 다른 모델명은 false.
     */
    public static boolean isM88DeviceName(String name) {
        if (name == null) return false;
        String s = name.trim().toUpperCase(Locale.ROOT);
        if (s.isEmpty()) return false;
        if (s.equals("M88")) return true;
        if (s.startsWith("M88_") || s.startsWith("M88-") || s.startsWith("M88 ")) return true;
        if (s.startsWith("M88PRO")) return true;
        return false;
    }

    // ------------------------------------------------------------------ misc

    public static String toHex(byte[] data) {
        if (data == null) return "";
        StringBuilder sb = new StringBuilder(data.length * 3);
        for (int i = 0; i < data.length; i++) {
            if (i > 0) sb.append(' ');
            sb.append(String.format(Locale.ROOT, "%02X", data[i] & 0xFF));
        }
        return sb.toString();
    }
}
