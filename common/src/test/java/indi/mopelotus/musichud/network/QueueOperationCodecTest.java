package indi.mopelotus.musichud.network;

import indi.mopelotus.musichud.beans.music.*;
import indi.mopelotus.musichud.beans.music.actions.MessagedResult;
import indi.mopelotus.musichud.network.payloads.ApiPayload;
import indi.mopelotus.musichud.network.payloads.requestResponseCycle.*;
import io.netty.buffer.Unpooled;
import org.junit.jupiter.api.Test;
import java.util.List;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class QueueOperationCodecTest {
    @Test void queueRequestsCarryPublicPlatformIdentityAndIndependentCorrelation() {
        var track = MusicDetail.fromTuneWeave(42, "qq:track:42", "track", "Track", 60_000, Album.NONE, List.of());
        var push = roundTrip(PushMusicToQueueRequest.CODEC, new PushMusicToQueueRequest(track));
        assertEquals("qq:track:42", push.getMusic().getSourceRef());
        var identity = UUID.randomUUID();
        var remove = roundTrip(RemoveMusicFromQueueRequest.CODEC, new RemoveMusicFromQueueRequest(42, identity));
        assertEquals(42, remove.getId());
        assertEquals(identity, remove.getQueueUniqueID());
    }

    @Test void serverFailureReasonAndAcceptanceSurviveTheWire() {
        var refused = roundTrip(PushMusicToQueueResponse.CODEC,
                new PushMusicToQueueResponse(MessagedResult.fail("invalid-resource", null)));
        assertEquals("invalid-resource", refused.getResult().message());
        var removed = roundTrip(RemoveMusicFromQueueResponse.CODEC,
                new RemoveMusicFromQueueResponse(MessagedResult.success(null)));
        assertEquals(indi.mopelotus.musichud.beans.music.actions.ActionResult.SUCCESS, removed.getResult().actionResult());
    }

    private static <T extends ApiPayload> T roundTrip(ByteBufCodec<T> codec, T source) {
        source.setRequestId(UUID.randomUUID());
        var buffer = Unpooled.buffer();
        try {
            codec.encode(buffer, source);
            for (int size = 0; size < buffer.writerIndex(); size++) {
                var partial = buffer.slice(0, size);
                assertThrows(RuntimeException.class, () -> codec.decode(partial));
            }
            T first = codec.decode(buffer.duplicate());
            T second = codec.decode(buffer.duplicate());
            assertNotSame(first, second);
            assertEquals(source.getRequestId(), first.getRequestId());
            second.setRequestId(UUID.randomUUID());
            assertEquals(source.getRequestId(), first.getRequestId());
            return first;
        } finally { buffer.release(); }
    }
}
