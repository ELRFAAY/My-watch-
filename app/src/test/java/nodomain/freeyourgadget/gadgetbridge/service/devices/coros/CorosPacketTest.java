package nodomain.freeyourgadget.gadgetbridge.service.devices.coros;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.fail;

import org.junit.Assert;
import org.junit.Test;

import java.util.concurrent.ThreadLocalRandom;
import org.junit.Test;

public class CorosPacketTest {

    @Test
    public void testSingleFindDeviceAck() {
        // real bytes: b4 00 01 01 (find device ack, captured from the watch)
        final CorosPacket packet = new CorosPacket.Assembler().offer(new byte[]{(byte) 0xb4, 0x00, 0x01, 0x01});
        assertEquals(0xb4, packet.getOpcode());
        assertEquals(1, packet.getPayloadLength());
        assertEquals(0x01, packet.getPayload()[0]);
    }

    @Test
    public void testSingleDndAck() {
        // real bytes: 86 00 01 01 (do not disturb ack, captured from the watch)
        final CorosPacket packet = new CorosPacket.Assembler().offer(new byte[]{(byte) 0x86, 0x00, 0x01, 0x01});
        assertEquals(0x86, packet.getOpcode());
        assertEquals(1, packet.getPayloadLength());
    }

    @Test
    public void testMultiFrameMessage() {
        final CorosPacket.Assembler asm = new CorosPacket.Assembler();
        // synthetic message: opcode 0xA5, 14 bytes of payload split across two frames
        final byte[] payload = new byte[14];
        ThreadLocalRandom.current().nextBytes(payload);
        final int sum = CorosProtocol.checksumOf(payload);

        // frame A: 10 bytes of data, remaining = 1 (one more frame to come)
        final byte[] frameA = {(byte) 0xa5, 0x01,
            payload[0], payload[1], payload[2], payload[3], payload[4],
            payload[5], payload[6], payload[7], payload[8], payload[9]};
        // frame B: last 4 bytes + checksum, remaining = 0 (final frame)
        final byte[] frameB = {(byte) 0xa5, 0x00,
            payload[10], payload[11], payload[12], payload[13], (byte) sum};

        assertNull("mid frame must not produce a packet", asm.offer(frameA));
        final CorosPacket packet = asm.offer(frameB);
        assertEquals(0xa5, packet.getOpcode());
        assertEquals(14, packet.getPayloadLength());
        Assert.assertArrayEquals(payload, packet.getPayload());
    }

    @Test
    public void testDesyncThrowsAndResets() {
        final CorosPacket.Assembler asm = new CorosPacket.Assembler();
        assertNull(asm.offer(new byte[]{(byte) 0xa5, 0x02, 0x01, 0x02, 0x03}));
        try {
            // remaining jumps 2 -> 7 instead of 2 -> 1: frame sequence desync
            asm.offer(new byte[]{(byte) 0xa5, 0x07, 0x04, 0x05});
            fail("expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
        }
        // the assembler must have reset itself: the next offer starts a fresh message
        final CorosPacket packet = asm.offer(new byte[]{(byte) 0xb4, 0x00, 0x01, 0x01});
        assertEquals(0xb4, packet.getOpcode());
    }

    @Test
    public void testOpcodeMismatchThrows() {
        final CorosPacket.Assembler asm = new CorosPacket.Assembler();
        assertNull(asm.offer(new byte[]{(byte) 0xa5, 0x02, 0x01, 0x02}));
        try {
            // opcode changes mid-message: must be rejected
            asm.offer(new byte[]{(byte) 0xb4, 0x01, 0x03});
            fail("expected IllegalArgumentException");
        } catch (final IllegalArgumentException expected) {
        }
    }
}
