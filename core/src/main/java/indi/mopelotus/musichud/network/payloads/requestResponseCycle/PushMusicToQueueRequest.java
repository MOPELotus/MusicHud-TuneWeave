package indi.mopelotus.musichud.network.payloads.requestResponseCycle;

import indi.mopelotus.musichud.beans.music.MusicDetail;
import indi.mopelotus.musichud.beans.music.PusherInfo;
import indi.mopelotus.musichud.interfaces.*;
import indi.mopelotus.musichud.network.*;
import indi.mopelotus.musichud.network.payloads.ApiRequestPayload;
import indi.mopelotus.musichud.server.api.MusicPlayerServerService;
import lombok.AllArgsConstructor;
import lombok.Getter;

/** Ephern/MusicHud Beta 1 (7cd9e2fb), LGPL-3.0; TuneWeave public resource binding. */
@Getter
@AllArgsConstructor
public class PushMusicToQueueRequest extends ApiRequestPayload {
    private final MusicDetail music;
    public static final ByteBufCodec<PushMusicToQueueRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(MusicDetail.CODEC, PushMusicToQueueRequest::getMusic, PushMusicToQueueRequest::new));
    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            RequestHandlerRegistry.autoRegisterOrderedPayload(PushMusicToQueueRequest.class, CODEC,
                    (request, player) -> ResponseResult.of(new PushMusicToQueueResponse(
                            MusicPlayerServerService.getInstance().pushMusicToQueue(request.getMusic(), PusherInfo.ofPlayer(player)))));
        }
    }
}
