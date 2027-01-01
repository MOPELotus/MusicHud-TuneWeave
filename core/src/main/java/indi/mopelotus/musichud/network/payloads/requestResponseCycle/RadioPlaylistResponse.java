package indi.mopelotus.musichud.network.payloads.requestResponseCycle;

import indi.mopelotus.musichud.interfaces.*;
import indi.mopelotus.musichud.network.*;
import indi.mopelotus.musichud.network.payloads.ApiResponsePayload;

public final class RadioPlaylistResponse extends ApiResponsePayload {
    public final String data;
    public RadioPlaylistResponse(String data) { this.data = data; }

    public static final ByteBufCodec<RadioPlaylistResponse> CODEC = RequestResponseCodecs.withCycleId(
            ByteBufCodec.composite(Codecs.LARGE_STRING_UTF8, (RadioPlaylistResponse response) -> response.data,
                    RadioPlaylistResponse::new));

    @RegisterMark
    public static class RegisterImpl implements CommonRegister {
        public void register() {
            INetworkRegister.getInstance().autoRegisterPayload(RadioPlaylistResponse.class, CODEC,
                    (response, player) -> RequestResponseManager.complete(response));
        }
    }
}
