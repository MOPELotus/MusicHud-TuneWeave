package indi.mopelotus.musichud.client.ui.hud.renderer;

import icyllis.modernui.mc.text.ModernStringSplitter;
import icyllis.modernui.mc.text.TextLayoutEngine;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.hud.metadata.Layout;
import indi.mopelotus.musichud.client.ui.hud.renderer.text.GradientSpec;
import indi.mopelotus.musichud.client.ui.hud.renderer.text.TextEdgeFade;
import indi.mopelotus.musichud.client.utils.ui.Easing;
import indi.mopelotus.musichud.interfaces.ClientConfig;
import lombok.Getter;
import lombok.Setter;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Style;

@Getter
@Setter
public class TextRenderer implements HudRenderer {
    private static final ClientConfig clientConfig = ClientConfig.getInstance();
    private int vanillaLineHeight = -1;
    private ModernStringSplitter modernStringSplitter = null;
    private TextStyle currentTextData;
    private Layout layout;
    private int baseColor;
    private float fontSize = -1;
    private boolean marqueeEnabled = true;
    private Position position;
    private int marqueeIntervalMillis = 5000;
    private Easing marqueeStartAndEndUpSpeedEasing = Easing.EASE_IN_OUT_SINE;
    private float marqueeSpaceWeight = 0.4f;
    private TextStyle nextTextData;
    private float transitionProgress = 1.0f;
    private boolean isTransitioning = false;
    private float transitionSpeed = 4.0f;
    private long lastUpdateTime = System.currentTimeMillis();
    private float marqueeDuration = 10000;
    private static final float MARQUEE_FADE_IN_MS = 200f;
    private String measuredCurrentText;
    private String measuredNextText;
    private float measuredHeight = -1;
    private float measuredDisplayWidth;

    public TextRenderer() {
        try {
            modernStringSplitter = TextLayoutEngine.getInstance().getStringSplitter();
        } catch (Throwable t) {
            MusicHud.getLogger(TextRenderer.class).debug("ModernTextEngine is disabled", t);
        }
    }

    public void configure(Layout layout, int baseColor, Position position) {
        configure(layout, baseColor, position, -1f, clientConfig.getEnableMarqueeText());
    }

    public void configure(Layout layout, int baseColor, Position position, float fontSize, boolean marquee) {
        this.fontSize = fontSize;
        this.marqueeEnabled = marquee;
        this.layout = layout;
        this.baseColor = baseColor;
        this.position = position;
    }

    public void setText(String text) {
        if (text == null) {
            text = "";
        }

        if (currentTextData == null) {
            // 第一次设置文本，直接显示
            currentTextData = new TextStyle(text, baseColor);
            transitionProgress = 1.0f;
            isTransitioning = false;
            nextTextData = null;
        } else if (text.equals(currentTextData.text)) {
            // 文本相同，无需过渡
            if (isTransitioning) {
                // 如果正在过渡，直接完成当前过渡
                currentTextData.text = text;
                transitionProgress = 1.0f;
                isTransitioning = false;
                nextTextData = null;
            }
        } else {
            // 文本不同，开始过渡
            if (isTransitioning) {
                // 如果已经在过渡中，有两种处理方式：
                // 1. 如果新文本与nextTextData相同，保持当前过渡
                // 2. 如果不同，重置过渡，重新开始
                if (nextTextData == null || !text.equals(nextTextData.text)) {
                    // 新文本不同，快速完成当前过渡，然后开始新的过渡
                    if (nextTextData != null) {
                        // 立即完成当前过渡
                        currentTextData = nextTextData;
                    }
                    // 开始新的过渡
                    nextTextData = new TextStyle(text, baseColor);
                    transitionProgress = 0.0f;
                    lastUpdateTime = System.currentTimeMillis();
                }
            } else {
                // 不在过渡中，开始新过渡
                nextTextData = new TextStyle(text, baseColor);
                transitionProgress = 0.0f;
                isTransitioning = true;
                lastUpdateTime = System.currentTimeMillis();
            }
        }
    }

    private void updateTransition() {
        if (!isTransitioning) return;

        long currentTime = System.currentTimeMillis();
        float deltaTime = (currentTime - lastUpdateTime) / 1000.0f;
        lastUpdateTime = currentTime;

        transitionProgress += deltaTime * transitionSpeed;

        if (transitionProgress >= 1.0f) {
            transitionProgress = 1.0f;
            if (nextTextData != null) {
                currentTextData = nextTextData;
            }
            nextTextData = null;
            isTransitioning = false;
        }
    }

    public void render(HudRenderContext context) {
        // 更新过渡进度
        updateTransition();

        if (layout == null || currentTextData == null || layout.getHeight() <= 0 || layout.getWidth() <= 0) {
            return;
        }

        if (vanillaLineHeight < 0) {
            vanillaLineHeight = Minecraft.getInstance().font.lineHeight;
        }

        float scale = (fontSize > 0 ? fontSize : layout.getHeight()) / vanillaLineHeight;

        Layout.AbsolutePosition absolutePosition = layout.calcAbsolutePosition(context);

        layout.pushClip(context);
        try {
            if (!isTransitioning || nextTextData == null) {
                renderText(context, currentTextData, absolutePosition, scale, 1.0f);
            } else {
                float oldAlpha = 1.0f - transitionProgress;
                if (oldAlpha > 0) {
                    renderText(context, currentTextData, absolutePosition, scale, oldAlpha);
                }

                float newAlpha = transitionProgress;
                if (newAlpha > 0) {
                    renderText(context, nextTextData, absolutePosition, scale, newAlpha);
                }
            }
        } finally {
            layout.popClip(context);
        }
    }

    private void renderText(HudRenderContext context, TextStyle textData, Layout.AbsolutePosition absolutePosition,
                            float scale, float alpha) {
        String text = textData.text;
        if (text == null || text.isEmpty()) return;

        // 计算带透明度的颜色
        int color = getColorWithAlpha(baseColor, alpha * layout.getEffectiveAlpha());

        // 计算位置
        float measuredWidth = measureWidth(text);
        float textRenderWidth = scale * measuredWidth;
        float layoutWidth = layout.getWidth();
        float height = scale * vanillaLineHeight;
        float y = absolutePosition.y() + Math.max(0, (layout.getHeight() - height) * 0.5f);
        boolean overflow = textRenderWidth > layoutWidth + 0.5f;
        boolean marquee = overflow && marqueeEnabled;
        if (overflow && !marquee) {
            text = trimToWidth(text, layoutWidth / scale);
            if (text.isEmpty()) return;
            measuredWidth = measureWidth(text);
            textRenderWidth = scale * measuredWidth;
        }
        float fadeWidth = 0;
        float leftStrength = 0;
        float x1 = marquee ? absolutePosition.x()
                : position.computeX(absolutePosition.x(), layoutWidth, textRenderWidth);
        float marqueeWidth = 0;
        float marqueeOffset = 0;
        if (marquee) {
            marqueeWidth = textRenderWidth + layoutWidth * marqueeSpaceWeight;
            long elapsedTime = System.currentTimeMillis() - lastUpdateTime;
            long cycle = (long) (marqueeDuration + marqueeIntervalMillis);
            float phase = cycle > 0 ? elapsedTime % cycle : 0;
            float marqueeElapsedTime = Math.max(0, phase - marqueeIntervalMillis);
            float marqueeProgress = marqueeDuration > 0
                    ? marqueeStartAndEndUpSpeedEasing.getInterpolation(marqueeElapsedTime / marqueeDuration) : 0;
            marqueeOffset = marqueeProgress * marqueeWidth;
            x1 -= marqueeOffset;
            fadeWidth = Math.min(height * 0.9f, layoutWidth * 0.4f);
            if (marqueeOffset <= textRenderWidth + 0.5f) {
                float start = Math.max(0f, marqueeIntervalMillis - MARQUEE_FADE_IN_MS);
                leftStrength = TextEdgeFade.smoothstep((phase - start) / MARQUEE_FADE_IN_MS);
            }
        }
        context.pushScissor((int) absolutePosition.x(), (int) absolutePosition.y(), (int) Math.ceil(absolutePosition.x() + layoutWidth), (int) Math.ceil(absolutePosition.y() + layout.getHeight()));
        try {
            HudRenderContext.Transforming transform = context.transform();
            try {
                float rightWidth = Math.min(fadeWidth, Math.max(0, textRenderWidth - layoutWidth));
                float rightStrength = rightWidth > 0 ? 1f : 0f;
                float left = absolutePosition.x();
                float right = left + layoutWidth;
                GradientSpec colorSpec = GradientSpec.flat(color);
                TextEdgeFade fade = TextEdgeFade.between(left, right, fadeWidth, rightWidth,
                        leftStrength, rightStrength, x1, scale);
                transform.translate(x1, y);
                drawRun(context, transform, scale, text, colorSpec.withEdgeFade(fade, measuredWidth));
                if (marquee
                        && marqueeWidth - marqueeOffset < layoutWidth) {
                    TextEdgeFade wrapFade = TextEdgeFade.between(left, right, fadeWidth, rightWidth,
                            leftStrength, rightStrength, x1 + marqueeWidth, scale);
                    transform.translate(marqueeWidth, 0);
                    drawRun(context, transform, scale, text, colorSpec.withEdgeFade(wrapFade, measuredWidth));
                }
            } finally {
                transform.end();
            }
        } finally {
            context.popScissor();
        }
    }

    private static void drawRun(HudRenderContext context, HudRenderContext.Transforming transform,
                                float scale, String text, GradientSpec colors) {
        transform.subTransform(child -> child.scale(scale).then(ignored ->
                context.drawGradientString(Minecraft.getInstance().font, text, 0, 0, colors, 1f)));
    }

    private int getColorWithAlpha(int baseColor, float alpha) {
        float a = ((baseColor >> 24) & 0xff) / 255.0f;
        int alphaValue = (int) (a * alpha * 255);
        // 确保 alpha 值在 0-255 范围内
        alphaValue = Math.clamp(alphaValue, 0, 255);
        // 将 Alpha 通道合并到颜色中 (ARGB 格式)
        return (alphaValue << 24) | (baseColor & 0x00FFFFFF);
    }

    public float measureDisplayWidth(float height) {
        String current = currentTextData == null ? "" : currentTextData.text;
        String next = nextTextData == null ? "" : nextTextData.text;
        if (height <= 0 || current.isEmpty() && next.isEmpty()) return 0;
        if (height == measuredHeight && current.equals(measuredCurrentText) && next.equals(measuredNextText)) {
            return measuredDisplayWidth;
        }
        if (vanillaLineHeight <= 0) vanillaLineHeight = Minecraft.getInstance().font.lineHeight;
        measuredCurrentText = current;
        measuredNextText = next;
        measuredHeight = height;
        // Reserve both runs during the fade. The box itself can be collapsed on narrow HUDs.
        float width = Math.max(measureWidth(current), measureWidth(next));
        measuredDisplayWidth = (float) Math.ceil(width * height / vanillaLineHeight);
        return measuredDisplayWidth;
    }

    private static ModernStringSplitter tryGetSplitter() {
        try {
            return TextLayoutEngine.getInstance().getStringSplitter();
        } catch (Throwable t) {
            return null;
        }
    }

    private String trimToWidth(String text, float maxWidth) {
        if (modernStringSplitter != null) {
            int maxIndex = modernStringSplitter.indexByWidth(text, maxWidth, Style.EMPTY);
            String trimmed = text.substring(0, maxIndex);
            if (maxIndex < text.length()) {
                trimmed = addEllipsis(trimmed);
            }
            return trimmed;
        }

        return trimWithVanilla(text, maxWidth);
    }

    private String trimWithVanilla(String text, float maxWidth) {
        float width = 0;
        int index = 0;
        final int len = text.length();
        while (index < len) {
            int codePoint = text.codePointAt(index);
            int cpLen = Character.charCount(codePoint);
            String cpStr = new String(new int[]{codePoint}, 0, 1);
            int w = Minecraft.getInstance().font.width(cpStr);
            if (width + w > maxWidth) {
                break;
            }
            width += w;
            index += cpLen;
        }

        String trimmed = text.substring(0, index);
        if (index < len) {
            trimmed = addEllipsis(trimmed);
        }
        return trimmed;
    }

    private String addEllipsis(String base) {
        if (base.length() <= 3) {
            return "";
        }
        int cut = Math.max(0, base.length() - 3);
        return base.substring(0, cut) + "...";
    }

    public static float measureTextWidth(String text, float fontSizePx) {
        if (text == null || text.isEmpty() || fontSizePx <= 0) return 0;
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft == null || minecraft.font == null || minecraft.font.lineHeight <= 0) return 0;
        return measureWidth(text) * fontSizePx / minecraft.font.lineHeight;
    }

    private static float measureWidth(String text) {
        ModernStringSplitter splitter = tryGetSplitter();
        if (splitter != null) {
            return splitter.measureText(text);
        }
        return Minecraft.getInstance().font.width(text);
    }

    public enum Position {
        LEFT {
            @Override
            float computeX(float startX, float boxWidth, float scaledMeasuredWidth) {
                return startX;
            }
        }, CENTER {
            @Override
            float computeX(float startX, float boxWidth, float scaledMeasuredWidth) {
                return startX + 0.5f * (boxWidth - scaledMeasuredWidth);
            }
        }, RIGHT {
            @Override
            float computeX(float startX, float boxWidth, float scaledMeasuredWidth) {
                return startX + boxWidth - scaledMeasuredWidth;
            }
        };

        abstract float computeX(float startX, float boxWidth, float scaledMeasuredWidth);
    }

    public static class TextStyle {
        public final int baseColor;
        public String text;

        public TextStyle(String text, int baseColor) {
            this.text = text;
            this.baseColor = baseColor;
        }
    }
}