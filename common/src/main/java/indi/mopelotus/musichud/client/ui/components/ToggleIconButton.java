package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.InsetDrawable;
import icyllis.modernui.graphics.drawable.Drawable;
import icyllis.modernui.view.MotionEvent;
import icyllis.modernui.widget.CheckableImageButton;
import icyllis.modernui.widget.ImageView;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;

import java.util.function.Supplier;

public class ToggleIconButton extends CheckableImageButton {
    private final CharSequence tooltipOn;
    private final CharSequence tooltipOff;
    private final Drawable checkedDrawable;
    private final Drawable uncheckedDrawable;

    public ToggleIconButton(Context context, ToggleTrackLikeStateButton.Appearance appearance) {
        this(context, appearance, false);
    }

    public ToggleIconButton(Context context, ToggleTrackLikeStateButton.Appearance appearance, boolean initialChecked) {
        this(context, appearance, initialChecked, 12, 16);
    }

    public ToggleIconButton(Context context, Appearance appearance, boolean initialChecked, int width, int height) {
        super(context);

        setScaleType(ImageView.ScaleType.CENTER_INSIDE);

        tooltipOn = appearance.tooltipOn.get();
        Image imageOn = appearance.imageOn.get();
        tooltipOff = appearance.tooltipOff.get();
        Image imageOff = appearance.imageOff.get();

        // Keep the clamped size when image alpha changes; StateListDrawable rebuilds constant states.
        var resources = getContext().getResources();
        checkedDrawable = new InsetDrawable(new ScaledImageDrawable(resources, imageOn, dp(width), dp(height)), dp(3));
        uncheckedDrawable = new InsetDrawable(new ScaledImageDrawable(resources, imageOff, dp(width), dp(height)), dp(3));

        setChecked(initialChecked);
        applyTooltip();
    }

    @Override
    public void setChecked(boolean checked) {
        super.setChecked(checked);
        setImageDrawable(checked ? checkedDrawable : uncheckedDrawable);
        applyTooltip();
    }

    protected void applyTooltip() {
        applyTooltip(isChecked() ? tooltipOn : tooltipOff);
    }

    protected void applyTooltip(CharSequence text) {
        Tooltip.attach(this, text);
        setContentDescription(text);
    }

    /** Disabled buttons must still show their tooltip, which the listener path skips. */
    @Override
    protected boolean dispatchHoverEvent(MotionEvent event) {
        Tooltip.handleHover(this, event);
        return super.dispatchHoverEvent(event);
    }

    public record Appearance(
            Supplier<CharSequence> tooltipOn,
            Supplier<CharSequence> tooltipOff,
            Supplier<Image> imageOn,
            Supplier<Image> imageOff) {
    }
}
