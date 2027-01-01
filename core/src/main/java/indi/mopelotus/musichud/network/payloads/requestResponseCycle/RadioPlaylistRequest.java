package indi.mopelotus.musichud.network.payloads.requestResponseCycle;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.interfaces.*;
import indi.mopelotus.musichud.network.*;
import indi.mopelotus.musichud.network.payloads.ApiRequestPayload;
import indi.mopelotus.musichud.server.playback.RadioPlaylists;

public final class RadioPlaylistRequest extends ApiRequestPayload {
    private final String data;
    public RadioPlaylistRequest(String data) { this.data = data; }

    public static final ByteBufCodec<RadioPlaylistRequest> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(Codecs.LARGE_STRING_UTF8, (RadioPlaylistRequest request) -> request.data,
                    RadioPlaylistRequest::new));

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            RequestHandlerRegistry.autoRegisterOrderedPayload(RadioPlaylistRequest.class, CODEC, (request, player) ->
                    ResponseResult.of(new RadioPlaylistResponse(RadioPlaylists.handle(
                            MusicHud.getConfigDirectory().resolve("musichud-tuneweave/radio"), player, request.data))));
        }
    }
}
