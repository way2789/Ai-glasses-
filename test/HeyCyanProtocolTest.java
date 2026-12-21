import com.way2789.aiglass.core.HeyCyanProtocol;
import com.way2789.aiglass.core.HeyCyanProtocol.BatteryStatus;
import com.way2789.aiglass.core.HeyCyanProtocol.MediaCount;
import com.way2789.aiglass.core.HeyCyanProtocol.Packet;
import com.way2789.aiglass.core.HeyCyanProtocol.PacketAssembler;
import com.way2789.aiglass.core.HeyCyanProtocol.ThumbnailAssembler;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;
import java.util.List;

/** Host-JVM tests for v1.6 M88 (HeyCyan) BLE protocol helpers (core/HeyCyanProtocol). */
public class HeyCyanProtocolTest {

    private static void check(boolean cond, String msg) {
        if (!cond) throw new AssertionError(msg);
    }

    private static byte[] hex(String s) {
        String[] parts = s.trim().split("\\s+");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i], 16);
        }
        return out;
    }

    private static void checkHex(byte[] actual, String expectedHex, String msg) {
        String got = HeyCyanProtocol.toHex(actual);
        String want = expectedHex.trim().toUpperCase();
        check(got.equals(want), msg + " expected [" + want + "] got [" + got + "]");
    }

    public static void main(String[] args) {
        // ---------------- CRC16/MODBUS (표준 체크값 포함)
        check(HeyCyanProtocol.crc16Modbus("123456789".getBytes()) == 0x4B37,
                "CRC16/MODBUS check value 123456789 -> 0x4B37");
        check(HeyCyanProtocol.crc16Modbus(new byte[0]) == 0xFFFF, "empty payload CRC -> 0xFFFF");

        // 02 01 01 (take photo). 참고 문서에는 0x5510 으로 적혀 있으나, 스펙의 알고리즘
        // (init 0xFFFF, reflected poly 0xA001, payload 만) 대로 계산하면 0x5010 이다. (LE 바이트 10 50)
        int crcPhoto = HeyCyanProtocol.crc16Modbus(hex("02 01 01"));
        check(crcPhoto == 0x5010, "CRC16(02 01 01) == 0x5010, got 0x" + Integer.toHexString(crcPhoto));

        // ---------------- UUID 상수
        check(HeyCyanProtocol.SERVICE_SERIAL.equals("de5bf728-d711-4e47-af26-65e3012a5dc7"), "service uuid");
        check(HeyCyanProtocol.CHAR_WRITE_SERIAL.equals("de5bf72a-d711-4e47-af26-65e3012a5dc7"), "write uuid");
        check(HeyCyanProtocol.CHAR_NOTIFY_SERIAL.equals("de5bf729-d711-4e47-af26-65e3012a5dc7"), "notify uuid");
        check(HeyCyanProtocol.SERVICE_NUS.equals("6e40fff0-b5a3-f393-e0a9-e50e24dcca9e"), "nus service");
        check(HeyCyanProtocol.CHAR_WRITE_NUS.equals("6e400002-b5a3-f393-e0a9-e50e24dcca9e"), "nus write");
        check(HeyCyanProtocol.CHAR_NOTIFY_NUS.equals("6e400003-b5a3-f393-e0a9-e50e24dcca9e"), "nus notify");
        check(HeyCyanProtocol.SERVICE_QCSDK.equals("7905fff0-b5ce-4e99-a40f-4b1e122d00d0"), "qcsdk service");
        check(HeyCyanProtocol.CHAR_WRITE_QCSDK.equals("7905fff1-b5ce-4e99-a40f-4b1e122d00d0"), "qcsdk write");
        check(HeyCyanProtocol.CHAR_NOTIFY_QCSDK.equals("7905fff2-b5ce-4e99-a40f-4b1e122d00d0"), "qcsdk notify");

        // ---------------- encode: take photo packet (BC 41 03 00 10 50 02 01 01)
        byte[] takePhoto = HeyCyanProtocol.takePhoto();
        checkHex(takePhoto, "BC 41 03 00 10 50 02 01 01", "takePhoto packet");
        check(takePhoto.length == 9, "takePhoto length 9");

        // ---------------- empty payload -> CRC FF FF
        byte[] queryBattery = HeyCyanProtocol.queryBattery();
        checkHex(queryBattery, "BC 42 00 00 FF FF", "queryBattery packet");
        byte[] heartbeat = HeyCyanProtocol.heartbeat();
        checkHex(heartbeat, "BC 45 00 00 FF FF", "heartbeat packet");
        byte[] deviceInfo = HeyCyanProtocol.queryDeviceInfo();
        checkHex(deviceInfo, "BC 43 00 00 FF FF", "queryDeviceInfo packet");
        byte[] thumbReq = HeyCyanProtocol.requestThumbnail();
        checkHex(thumbReq, "BC FD 00 00 FF FF", "requestThumbnail packet");

        // ---------------- sync time: unix timestamp LE32
        byte[] sync = HeyCyanProtocol.syncTime(1700000000L); // 0x6553F100
        check(sync[0] == (byte) 0xBC && sync[1] == 0x40, "syncTime header");
        check(sync[2] == 4 && sync[3] == 0, "syncTime payload len 4");
        checkHex(Arrays.copyOfRange(sync, 6, 10), "00 F1 53 65", "syncTime LE32 payload");
        check(sync[4] == (byte) (HeyCyanProtocol.crc16Modbus(Arrays.copyOfRange(sync, 6, 10)) & 0xFF),
                "syncTime CRC low byte");

        // ---------------- command payloads (0x41 GLASSES_CONTROL)
        checkHex(payloadOf(HeyCyanProtocol.startVideo()), "02 01 02", "startVideo payload");
        checkHex(payloadOf(HeyCyanProtocol.stopVideo()), "02 01 03", "stopVideo payload");
        checkHex(payloadOf(HeyCyanProtocol.takeAiPhoto()), "02 01 06 02 02 02", "takeAiPhoto payload");
        checkHex(payloadOf(HeyCyanProtocol.startSpeech()), "02 01 07", "startSpeech payload");
        checkHex(payloadOf(HeyCyanProtocol.startAudio()), "02 01 08", "startAudio payload");
        checkHex(payloadOf(HeyCyanProtocol.stopSpeech()), "02 01 0B", "stopSpeech payload");
        checkHex(payloadOf(HeyCyanProtocol.stopAudio()), "02 01 0C", "stopAudio payload");
        checkHex(payloadOf(HeyCyanProtocol.findDevice()), "02 01 0D", "findDevice payload");
        checkHex(payloadOf(HeyCyanProtocol.startTranslate()), "02 01 12", "startTranslate payload");
        checkHex(payloadOf(HeyCyanProtocol.stopTranslate()), "02 01 13", "stopTranslate payload");
        checkHex(payloadOf(HeyCyanProtocol.queryMediaCount()), "02 04", "queryMediaCount payload");
        check(decodeOrFail(HeyCyanProtocol.takePhoto()).cmdId == 0x41, "takePhoto cmdId 0x41");
        check(decodeOrFail(HeyCyanProtocol.queryMediaCount()).cmdId == 0x41, "queryMediaCount cmdId 0x41");

        // ---------------- decode round-trip / invalid
        Packet decoded = HeyCyanProtocol.decodePacket(takePhoto);
        check(decoded != null && decoded.cmdId == 0x41, "decode takePhoto cmdId");
        checkHex(decoded.payload, "02 01 01", "decode takePhoto payload");
        Packet emptyDecoded = HeyCyanProtocol.decodePacket(queryBattery);
        check(emptyDecoded != null && emptyDecoded.cmdId == 0x42 && emptyDecoded.payload.length == 0,
                "decode empty battery packet");
        byte[] corrupted = takePhoto.clone();
        corrupted[4] ^= 0x01;
        check(HeyCyanProtocol.decodePacket(corrupted) == null, "corrupted CRC -> null");
        check(HeyCyanProtocol.decodePacket(new byte[]{0x00, 0x41, 0x00, 0x00, (byte) 0xFF, (byte) 0xFF}) == null,
                "bad magic -> null");
        check(HeyCyanProtocol.decodePacket(new byte[]{(byte) 0xBC, 0x41, 0x03, 0x00}) == null,
                "truncated -> null");

        // ---------------- PacketAssembler: split chunks & multiple packets & resync
        PacketAssembler assembler = new PacketAssembler();
        byte[] combined = concat(takePhoto, heartbeat, queryBattery);
        // feed in awkward pieces (2 / 5 / 1 / rest)
        check(assembler.feed(Arrays.copyOfRange(combined, 0, 2)).isEmpty(), "partial header -> no packet");
        check(assembler.feed(Arrays.copyOfRange(combined, 2, 7)).isEmpty(), "partial body -> no packet");
        check(assembler.feed(Arrays.copyOfRange(combined, 7, 8)).isEmpty(), "still partial -> no packet");
        List<Packet> packets = assembler.feed(Arrays.copyOfRange(combined, 8, combined.length));
        check(packets.size() == 3, "3 packets assembled, got " + packets.size());
        check(packets.get(0).cmdId == 0x41 && packets.get(1).cmdId == 0x45 && packets.get(2).cmdId == 0x42,
                "assembled cmd order 41 45 42");
        checkHex(packets.get(0).payload, "02 01 01", "assembled photo payload");
        check(packets.get(1).payload.length == 0, "assembled heartbeat empty payload");
        check(assembler.buffered() == 0, "assembler empty after full packet");

        // garbage + false magic (known cmd id, bad CRC) before a valid packet
        byte[] garbage = hex("00 11 22 BC 99 01 00 00 00"); // 0x99 is unknown cmdId -> skipped
        byte[] falseMagic = hex("BC 41 03 00 00 00 02 01 01"); // known cmd, bad CRC -> resync
        byte[] stream = concat(garbage, falseMagic, takePhoto, heartbeat);
        List<Packet> resynced = new PacketAssembler().feed(stream);
        check(resynced.size() == 2, "resync finds 2 valid packets after garbage, got " + resynced.size());
        check(resynced.get(0).cmdId == 0x41 && resynced.get(1).cmdId == 0x45, "resynced packets 41,45");
        checkHex(resynced.get(0).payload, "02 01 01", "resynced payload intact");

        // false magic split across chunk boundary
        PacketAssembler splitMagic = new PacketAssembler();
        check(splitMagic.feed(new byte[]{0x00, (byte) 0xBC}).isEmpty(), "magic at chunk tail buffered");
        List<Packet> afterSplit = splitMagic.feed(Arrays.copyOfRange(takePhoto, 1, takePhoto.length));
        check(afterSplit.size() == 1 && afterSplit.get(0).cmdId == 0x41, "packet completes across magic boundary");

        // large payload (> 244 bytes) round trip through chunks
        byte[] bigPayload = new byte[300];
        for (int i = 0; i < bigPayload.length; i++) bigPayload[i] = (byte) (i * 7);
        byte[] bigPacket = HeyCyanProtocol.encodePacket(HeyCyanProtocol.CMD_DEVICE_INFO, bigPayload);
        check(bigPacket.length == 306, "big packet length 306");
        PacketAssembler bigAssembler = new PacketAssembler();
        List<Packet> bigOut = null;
        for (int off = 0; off < bigPacket.length; off += 20) {
            int end = Math.min(bigPacket.length, off + 20);
            List<Packet> got = bigAssembler.feed(Arrays.copyOfRange(bigPacket, off, end));
            if (!got.isEmpty()) bigOut = got;
        }
        check(bigOut != null && bigOut.size() == 1, "large packet reassembled");
        check(Arrays.equals(bigOut.get(0).payload, bigPayload), "large payload bytes equal");

        // ---------------- battery parsing
        BatteryStatus b1 = HeyCyanProtocol.parseBattery(hex("64 00"));
        check(b1 != null && b1.level == 100 && !b1.charging, "battery 100% not charging");
        BatteryStatus b2 = HeyCyanProtocol.parseBattery(hex("37 01"));
        check(b2 != null && b2.level == 55 && b2.charging, "battery 55% charging");
        BatteryStatus b3 = HeyCyanProtocol.parseBattery(new byte[]{42});
        check(b3 != null && b3.level == 42 && !b3.charging, "battery 1-byte payload");
        check(HeyCyanProtocol.parseBattery(hex("65 00")) == null, "battery level > 100 invalid");
        check(HeyCyanProtocol.parseBattery(null) == null, "battery null payload invalid");
        check(HeyCyanProtocol.parseBattery(new byte[0]) == null, "battery empty payload invalid");

        // ---------------- media count parsing
        MediaCount m1 = HeyCyanProtocol.parseMediaCount(hex("02 04 05 00 02 00 03 00"));
        check(m1 != null && m1.images == 5 && m1.videos == 2 && m1.records == 3, "media count with header");
        check(m1.total() == 10, "media total");
        MediaCount m2 = HeyCyanProtocol.parseMediaCount(hex("07 00 01 00 00 00"));
        check(m2 != null && m2.images == 7 && m2.videos == 1 && m2.records == 0, "media count raw 6 bytes");
        check(HeyCyanProtocol.parseMediaCount(hex("02 04 05 00")) == null, "media count too short -> null");
        check(HeyCyanProtocol.parseMediaCount(null) == null, "media count null -> null");

        // ---------------- device info parsing
        byte[] infoBytes = concat("A02S_1.00.17_251030".getBytes(), new byte[]{0, 0, 0});
        check("A02S_1.00.17_251030".equals(HeyCyanProtocol.parseDeviceInfo(infoBytes)),
                "device info trims trailing NULs");
        check("".equals(HeyCyanProtocol.parseDeviceInfo(null)), "device info null -> empty");
        check("".equals(HeyCyanProtocol.parseDeviceInfo(new byte[]{0, 0})), "device info all NULs -> empty");

        // ---------------- 0x73 data reporting helpers
        check(HeyCyanProtocol.isAiPhotoCapturedEvent(hex("02 00 0C 01 00")), "AI photo captured event");
        check(!HeyCyanProtocol.isAiPhotoCapturedEvent(hex("03 01")), "mic event is not AI photo event");
        check(HeyCyanProtocol.isMicStartedEvent(hex("03 01")), "mic started event");
        check(!HeyCyanProtocol.isMicStartedEvent(null), "null is not mic event");

        // ---------------- 0xFD thumbnail assembly (5-byte header + JPEG split across packets)
        byte[] jpeg = concat(hex("FF D8 FF E0 00 10 4A 46 49 46 00 01"), hex("01 02 03 04 05 06 07 08 FF D9"));
        byte[] fdp1 = concat(hex("01 0C 00 00 00"), Arrays.copyOfRange(jpeg, 0, 8));
        byte[] fdp2 = Arrays.copyOfRange(jpeg, 8, jpeg.length);
        ThumbnailAssembler ta = new ThumbnailAssembler();
        check(ta.feed(fdp1) == null, "thumbnail partial -> null");
        byte[] done = ta.feed(fdp2);
        check(done != null, "thumbnail completes on second packet");
        check(Arrays.equals(done, jpeg), "thumbnail equals original JPEG bytes (SOI..EOI)");
        check(done[0] == (byte) 0xFF && done[1] == (byte) 0xD8, "thumbnail starts with SOI");
        check(done[done.length - 2] == (byte) 0xFF && done[done.length - 1] == (byte) 0xD9,
                "thumbnail ends with EOI");
        check(ta.buffered() == 0, "thumbnail assembler reset after complete");

        // raw JPEG single packet (no header)
        byte[] rawJpeg = hex("FF D8 FF E0 11 22 FF D9");
        byte[] rawDone = new ThumbnailAssembler().feed(rawJpeg);
        check(rawDone != null && Arrays.equals(rawDone, rawJpeg), "raw single-packet JPEG");

        // trailing garbage after EOI stays out
        byte[] withTail = concat(fdp1, fdp2, hex("00 00"));
        byte[] tailDone = new ThumbnailAssembler().feed(withTail);
        check(tailDone != null && Arrays.equals(tailDone, jpeg), "bytes after EOI are trimmed");

        // split inside SOI marker (FF | D8 ...)
        ThumbnailAssembler ts = new ThumbnailAssembler();
        check(ts.feed(hex("01 0C 00 00 00 FF")) == null, "split inside SOI -> null");
        byte[] secondHalf = ts.feed(hex("D8 FF E0 01 02 FF D9"));
        check(secondHalf != null && Arrays.equals(secondHalf, hex("FF D8 FF E0 01 02 FF D9")),
                "SOI split across packets reassembled");

        // ---------------- M88 device name matching
        check(HeyCyanProtocol.isM88DeviceName("M88"), "M88");
        check(HeyCyanProtocol.isM88DeviceName("M88_1A2B"), "M88_suffix");
        check(HeyCyanProtocol.isM88DeviceName("M88 Pro"), "M88 Pro");
        check(HeyCyanProtocol.isM88DeviceName("M88Pro"), "M88Pro");
        check(HeyCyanProtocol.isM88DeviceName(" m88 "), "lowercase/trim M88");
        check(HeyCyanProtocol.isM88DeviceName("M88-AB12"), "M88-dash");
        check(!HeyCyanProtocol.isM88DeviceName("M88X"), "M88X is not M88");
        check(!HeyCyanProtocol.isM88DeviceName("XM88"), "XM88 is not M88");
        check(!HeyCyanProtocol.isM88DeviceName("M880"), "M880 is not M88");
        check(!HeyCyanProtocol.isM88DeviceName("M02S_D1BA"), "M02S is not M88");
        check(!HeyCyanProtocol.isM88DeviceName(""), "empty name");
        check(!HeyCyanProtocol.isM88DeviceName(null), "null name");

        System.out.println("HeyCyanProtocolTest OK");
    }

    private static Packet decodeOrFail(byte[] packet) {
        Packet p = HeyCyanProtocol.decodePacket(packet);
        if (p == null) throw new AssertionError("decode failed for " + HeyCyanProtocol.toHex(packet));
        return p;
    }

    private static byte[] payloadOf(byte[] packet) {
        return decodeOrFail(packet).payload;
    }

    private static byte[] concat(byte[]... parts) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] p : parts) out.write(p, 0, p.length);
        return out.toByteArray();
    }
}
