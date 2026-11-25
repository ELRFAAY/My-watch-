package nodomain.freeyourgadget.gadgetbridge.util;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import nodomain.freeyourgadget.gadgetbridge.model.MusicSpec;
import nodomain.freeyourgadget.gadgetbridge.model.MusicStateSpec;

public class MediaManagerTest {

    @Test
    public void onSetMusicInfo_preservesPlaybackStateAndAvoidsSpuriousStateChange() {
        MediaManager mediaManager = new MediaManager(null);

        MusicStateSpec paused = new MusicStateSpec(
                (byte) MusicStateSpec.STATE_PAUSED,
                42,
                0,
                (byte) MusicStateSpec.STATE_UNKNOWN,
                (byte) MusicStateSpec.STATE_UNKNOWN
        );
        assertTrue(mediaManager.onSetMusicState(paused));

        MusicSpec track1 = new MusicSpec();
        track1.setTrack("Track 1");
        track1.setArtist("Artist A");
        assertTrue(mediaManager.onSetMusicInfo(track1));

        // Track change must not clobber PAUSED -> STATE_PLAYING (0) or zero out position
        MusicStateSpec currentState = mediaManager.getBufferMusicStateSpec();
        assertNotNull(currentState);
        assertEquals((byte) MusicStateSpec.STATE_PAUSED, currentState.getState());
        assertEquals(42, currentState.getPosition());

        // Subsequent unchanged state notification must not trigger a duplicate packet
        MusicStateSpec samePaused = new MusicStateSpec(
                (byte) MusicStateSpec.STATE_PAUSED,
                42,
                0,
                (byte) MusicStateSpec.STATE_UNKNOWN,
                (byte) MusicStateSpec.STATE_UNKNOWN
        );
        assertFalse(mediaManager.onSetMusicState(samePaused));
    }

    @Test
    public void onSetMusicInfo_preservesPlayingPositionAndTriggersSingleUpdate() {
        MediaManager mediaManager = new MediaManager(null);

        MusicStateSpec playing = new MusicStateSpec(
                (byte) MusicStateSpec.STATE_PLAYING,
                15,
                100,
                (byte) MusicStateSpec.STATE_UNKNOWN,
                (byte) MusicStateSpec.STATE_UNKNOWN
        );
        assertTrue(mediaManager.onSetMusicState(playing));

        MusicSpec nextTrack = new MusicSpec();
        nextTrack.setTrack("Track 2");
        nextTrack.setArtist("Artist B");
        assertTrue(mediaManager.onSetMusicInfo(nextTrack));

        MusicStateSpec currentState = mediaManager.getBufferMusicStateSpec();
        assertNotNull(currentState);
        assertEquals((byte) MusicStateSpec.STATE_PLAYING, currentState.getState());
        assertEquals(15, currentState.getPosition());

        // Identical PLAYING state immediately following NotificationListener.onSetMusicInfo
        // must return false so device providers do not transmit duplicate music updates.
        MusicStateSpec samePlaying = new MusicStateSpec(
                (byte) MusicStateSpec.STATE_PLAYING,
                15,
                100,
                (byte) MusicStateSpec.STATE_UNKNOWN,
                (byte) MusicStateSpec.STATE_UNKNOWN
        );
        assertFalse(mediaManager.onSetMusicState(samePlaying));
    }

    @Test
    public void onSetMusicInfo_handlesNullStateAndDuplicateTrackInfo() {
        MediaManager mediaManager = new MediaManager(null);

        MusicSpec track = new MusicSpec();
        track.setTrack("Track A");
        track.setArtist("Artist A");

        assertTrue(mediaManager.onSetMusicInfo(track));
        assertNull(mediaManager.getBufferMusicStateSpec());
        assertFalse(mediaManager.onSetMusicInfo(track));
        assertFalse(mediaManager.onSetMusicInfo(null));
    }
}
