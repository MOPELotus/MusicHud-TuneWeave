package indi.mopelotus.musichud.client.ui.hud.metadata;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.audio.NowPlayingInfo;
import indi.mopelotus.musichud.client.ui.render.pipeline.SceneUniform;
import indi.mopelotus.musichud.client.ui.render.pipeline.Std140Sizes;
import indi.mopelotus.musichud.client.ui.render.pipeline.Std140Writer;
import indi.mopelotus.musichud.client.utils.ui.Transitionable;
import lombok.EqualsAndHashCode;
import lombok.Getter;
import lombok.Setter;

@EqualsAndHashCode
public class DynamicStatusUniform implements SceneUniform {
    private static volatile DynamicStatusUniform instance;
    @Getter
    @Setter
    Transitionable<?> transitionable;
    public static final int UBO_SIZE = Std140Sizes.calc().putVec4().align(16).get();
    private static final NowPlayingInfo NOW_PLAYING_INFO = NowPlayingInfo.getInstance();

    public static DynamicStatusUniform getInstance() {
        if (instance == null) {
            synchronized (DynamicStatusUniform.class) {
                if (instance == null) {
                    instance = new DynamicStatusUniform();
                }
            }
        }
        return instance;
    }
    private DynamicStatusUniform() {}

    @Override
    public String getUBOName() {
        return "MHDynamicStatus";
    }

    @Override
    public int getUBOSize() {
        return UBO_SIZE;
    }

    @Override
    public void write(Std140Writer builder) {
        builder.putVec4(
                (float) MusicHud.getRunningMillis() / 1000,
                NOW_PLAYING_INFO.getProgressRate(),
                transitionable == null ? 0 : transitionable.getProgress(),
                0
        );
    }
}
