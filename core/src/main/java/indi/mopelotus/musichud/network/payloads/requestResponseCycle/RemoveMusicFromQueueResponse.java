package indi.mopelotus.musichud.network.payloads.requestResponseCycle;

import indi.mopelotus.musichud.beans.music.actions.MessagedResult;
import indi.mopelotus.musichud.interfaces.*;
import indi.mopelotus.musichud.network.*;
import indi.mopelotus.musichud.network.payloads.ApiResponsePayload;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Ephern/MusicHud Beta 1 (7cd9e2fb), LGPL-3.0. */
@Getter
@AllArgsConstructor
public class RemoveMusicFromQueueResponse extends ApiResponsePayload {
    private final MessagedResult<Void> result;
    public static final ByteBufCodec<RemoveMusicFromQueueResponse> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(MessagedResult.codec(Codecs.VOID), RemoveMusicFromQueueResponse::getResult, RemoveMusicFromQueueResponse::new));
    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            INetworkRegister.getInstance().autoRegisterPayload(RemoveMusicFromQueueResponse.class, CODEC,
                    (response, player) -> RequestResponseManager.complete(response));
        }
    }
}
