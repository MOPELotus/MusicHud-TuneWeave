package indi.mopelotus.musichud.network.payloads.requestResponseCycle;

import indi.mopelotus.musichud.interfaces.*;
import indi.mopelotus.musichud.network.*;
import indi.mopelotus.musichud.network.payloads.ApiRequestPayload;
import indi.mopelotus.musichud.server.api.MusicPlayerServerService;
import lombok.AllArgsConstructor;
import lombok.Getter;
import java.util.UUID;

/** Ephern/MusicHud Beta 1 (7cd9e2fb), LGPL-3.0. */
@Getter
@AllArgsConstructor
public class RemoveMusicFromQueueRequest extends ApiRequestPayload {
    private final long id;
    private final UUID queueUniqueID;
    public static final ByteBufCodec<RemoveMusicFromQueueRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(Codecs.LONG, RemoveMusicFromQueueRequest::getId,
                    Codecs.UUID, RemoveMusicFromQueueRequest::getQueueUniqueID, RemoveMusicFromQueueRequest::new));
    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            RequestHandlerRegistry.autoRegisterOrderedPayload(RemoveMusicFromQueueRequest.class, CODEC,
                    (request, player) -> ResponseResult.of(new RemoveMusicFromQueueResponse(
                            MusicPlayerServerService.getInstance().removeMusicDetailFromQueue(request.getId(), request.getQueueUniqueID(), player.getUUID()))));
        }
    }
}
