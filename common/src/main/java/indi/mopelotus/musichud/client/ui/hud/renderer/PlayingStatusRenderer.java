package indi.mopelotus.musichud.client.ui.hud.renderer;

import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.audio.StreamAudioPlayer;
import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.ResourceLocation;

public class PlayingStatusRenderer implements HudRenderer {
    // From Lucide Icons
    public static final ResourceLocation LOADING_ICON_LOCATION;
    public static final ResourceLocation RETRYING_ICON_LOCATION;
    public static final ResourceLocation ERROR_ICON_LOCATION;
    public static final ResourceLocation PLAYING_CONNECTED_ICON_LOCATION;
    public static final ResourceLocation PLAYING_ISOLATED_LOCATION;
    public static final ResourceLocation MUTED_LOCATION;

    static {
        LOADING_ICON_LOCATION = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "textures/gui/icons/loader_circle.png");
        RETRYING_ICON_LOCATION = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "textures/gui/icons/rotate_cw.png");
        ERROR_ICON_LOCATION = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "textures/gui/icons/circle_x.png");
        PLAYING_CONNECTED_ICON_LOCATION = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "textures/gui/icons/link.png");
        PLAYING_ISOLATED_LOCATION = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "textures/gui/icons/unlink.png");
        MUTED_LOCATION = ResourceLocation.fromNamespaceAndPath(MusicHud.MOD_ID, "textures/gui/icons/volume_x.png");
    }

    private static volatile PlayingStatusRenderer instance;
    private final ClientConfig clientConfig = ClientConfig.getInstance();
    StreamAudioPlayer.Status status;
    @Getter
    private Layout layout;
    @Setter
    private boolean visibility = true;
    private ResourceLocation currentResourceLocation;

    public static PlayingStatusRenderer getInstance() {
        if (instance == null) {
            synchronized (PlayingStatusRenderer.class) {
                if (instance == null)
                    instance = new PlayingStatusRenderer();
            }
        }
        return instance;
    }

    public void configure(Layout layout) {
        this.layout = layout;
    }

    public void updateStatus(StreamAudioPlayer.Status status) {
        if (status != null) {
            this.status = status;
        }
        if (this.status == null) return;
        currentResourceLocation = switch (this.status) {
            case BUFFERING -> LOADING_ICON_LOCATION;
            case RETRYING -> RETRYING_ICON_LOCATION;
            case ERROR -> ERROR_ICON_LOCATION;
            default -> {
                if (clientConfig.getMuted()) {
                    yield MUTED_LOCATION;
                } else if (MusicHud.getConnectStatus() == MusicHud.ConnectStatus.CONNECTED) {
                    yield PLAYING_CONNECTED_ICON_LOCATION;
                } else if (MusicHud.getConnectStatus() == MusicHud.ConnectStatus.NOT_CONNECTED) {
                    yield PLAYING_ISOLATED_LOCATION;
                } else {
                    yield null;
                }
            }
        };
    }

    @Override
    public void render(HudRenderContext hudRenderContext) {
        ResourceLocation currentResourceLocation1 = currentResourceLocation;
        if (layout != null && currentResourceLocation1 != null && visibility && layout.getWidth() >= 1 && layout.getHeight() >= 1) {
            float rotationRadians;
            if (currentResourceLocation1 == RETRYING_ICON_LOCATION || currentResourceLocation1 == LOADING_ICON_LOCATION) {
                rotationRadians = (float) ((Math.PI * 2) * ((float) (System.currentTimeMillis() % 1000) / 1000));
            } else {
                rotationRadians = 0;
            }

            Layout.AbsolutePosition absolutePosition = layout.calcAbsolutePosition(hudRenderContext);
            float side = Math.min(layout.getWidth(), layout.getHeight());
            float centerX = absolutePosition.x() + layout.getWidth() / 2;
            float centerY = absolutePosition.y() + layout.getHeight() / 2;

            hudRenderContext.nextStratum();
            layout.pushClip(hudRenderContext);
            try {
                hudRenderContext.transform()
                        .translate(centerX, centerY)
                        .rotate(rotationRadians)
                        .scale(side / 64f)
                        .translate(-32, -32)
                        .end(transforming -> {
                            hudRenderContext.blit(RenderPipelines.GUI_TEXTURED, currentResourceLocation1, 0, 0, 0, 0, 64, 64, 64, 64, 64, 64,
                                net.minecraft.util.ARGB.color(layout.getEffectiveAlpha(), 0xFFFFFF));
                        });
            } finally {
                layout.popClip(hudRenderContext);
            }
        }
    }

    public boolean isVisible() {
        return visibility && currentResourceLocation != null;
    }
}
