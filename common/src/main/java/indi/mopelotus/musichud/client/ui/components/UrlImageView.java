package indi.mopelotus.musichud.client.ui.components;

import icyllis.modernui.animation.Animator;
import icyllis.modernui.animation.AnimatorListener;
import icyllis.modernui.animation.AnimatorSet;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.graphics.Bitmap;
import icyllis.modernui.graphics.Image;
import icyllis.modernui.graphics.drawable.RoundedImageDrawable;
import icyllis.modernui.graphics.drawable.StateListDrawable;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.util.ColorStateList;
import icyllis.modernui.util.StateSet;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewTreeObserver;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.drawable.ScaledImageDrawable;
import indi.mopelotus.musichud.client.utils.ui.InsetBackgroundFactory;
import indi.mopelotus.musichud.client.utils.image.ImageUtils;
import indi.mopelotus.musichud.client.utils.image.ClientGraphicsResources;
import indi.mopelotus.musichud.client.utils.image.UiImageCache;
import lombok.NonNull;
import net.minecraft.client.resources.language.I18n;

import java.util.concurrent.CompletableFuture;

import static icyllis.modernui.view.ViewGroup.LayoutParams.MATCH_PARENT;
import static icyllis.modernui.view.ViewGroup.LayoutParams.WRAP_CONTENT;

public class UrlImageView extends FrameLayout {
    private final ProgressBar progressRing;
    private final ImageButton retryButton;
    private final LinearLayout errorLayout;
    private final int detectBorder;
    private boolean circular = false;
    private ImageView imageView;
    private ImageView nextImageView;
    private String currentURLString;
    private int loadTargetWidth, loadTargetHeight;
    private int cornerRadius = -1;
    // 延迟加载相关字段
    private String pendingUrl = null;
    private boolean hasLoadedImage = false;
    private boolean isAttachedToWindow = false;
    private final indi.mopelotus.musichud.client.ui.ImagePublication<Bitmap> publication =
            new indi.mopelotus.musichud.client.ui.ImagePublication<>(MuiModApi::postToUiThread, Bitmap::close);
    private CompletableFuture<Bitmap> pendingThumbnail;
    private int effectiveLoadW, effectiveLoadH;
    private boolean loadFailed;
    private AnimatorSet activeAnimation;
    private int transitionDuration = 400;

    public void setTransitionDuration(int millis) { transitionDuration = Math.max(0, millis); }
    private final java.util.Map<ImageView, UiImageCache.Texture> ownedImages = new java.util.IdentityHashMap<>();
    // 滚动监听器
    private final ViewTreeObserver.OnScrollChangedListener scrollListener = this::checkVisibilityAndLoad;
    private final ViewTreeObserver.OnPreDrawListener preDrawListener = () -> {
        checkVisibilityAndLoad();
        return true;
    };
    private float aspectRatio = 1.0f; // 默认长宽比
    private boolean squareCrop;
    private boolean autoSquareCrop = true;

    public UrlImageView(Context context) {
        super(context);

        if (cornerRadius == -1) {
            cornerRadius = dp(20);
        }
        detectBorder = dp(128);

        imageView = new ImageView(context);
        nextImageView = new ImageView(context);
        nextImageView.setAlpha(0f);
        imageView.setAdjustViewBounds(true);
        nextImageView.setAdjustViewBounds(true);
        imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        nextImageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        addView(imageView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
        addView(nextImageView, new LayoutParams(MATCH_PARENT, MATCH_PARENT));

        progressRing = new ProgressBar(context);
        progressRing.setIndeterminate(true);
        progressRing.setIndeterminateTintList(ColorStateList.valueOf(Theme.EMPHASIZE_TEXT_COLOR));
        progressRing.setVisibility(GONE);

        var params = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
        params.gravity = Gravity.CENTER;
        addView(progressRing, params);

        errorLayout = new LinearLayout(context);
        errorLayout.setOrientation(LinearLayout.VERTICAL);
        errorLayout.setGravity(Gravity.CENTER);
        errorLayout.setVisibility(GONE);

        retryButton = new ImageButton(context);
        retryButton.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
        StateListDrawable icon = new StateListDrawable();
        var resources = context.getResources();
        Image rotate = ImageUtils.getImageFromResource("/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/rotate_ccw.png");
        if (rotate != null) {
            icon.addState(StateSet.get(StateSet.VIEW_STATE_HOVERED),
                    new ScaledImageDrawable(resources, rotate, dp(12), dp(20)));
        }
        Image off = ImageUtils.getImageFromResource("/assets/" + MusicHud.MOD_ID + "/textures/gui/icons/image_off.png");
        if (off != null) {
            icon.addState(StateSet.WILD_CARD, new ScaledImageDrawable(resources, off, dp(12), dp(20)));
        }
        retryButton.setImageDrawable(icon);
        InsetBackgroundFactory background = InsetBackgroundFactory.builder()
                .padding(new InsetBackgroundFactory.Padding(dp(8), dp(8), dp(8), dp(8)))
                .cornerRadius(dp(4)).inset(dp(1)).build();
        background.applyBackgroundTo(retryButton);
        retryButton.setOnClickListener(v -> {
            if (currentURLString != null) {
                loadUrl(currentURLString, loadTargetWidth, loadTargetHeight);
            }
        });
        errorLayout.addView(retryButton, new LinearLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        addView(errorLayout, new LayoutParams(MATCH_PARENT, MATCH_PARENT));
    }

    public void setAspectRatio(float aspectRatio) {
        this.aspectRatio = aspectRatio;
        requestLayout();
    }

    public void setCornerRadius(int cornerRadius) {
        if (this.cornerRadius == cornerRadius) return;
        this.cornerRadius = cornerRadius;
        applyCornerRadius(imageView.getDrawable());
        applyCornerRadius(nextImageView.getDrawable());
    }

    @Override
    protected void onSizeChanged(int width, int height, int oldWidth, int oldHeight) {
        super.onSizeChanged(width, height, oldWidth, oldHeight);
        applyCornerRadius(imageView.getDrawable());
        applyCornerRadius(nextImageView.getDrawable());
    }

    private void applyCornerRadius(icyllis.modernui.graphics.drawable.Drawable drawable) {
        if (!(drawable instanceof RoundedImageDrawable rounded) || rounded.isCircular()) return;
        int intrinsicWidth = rounded.getIntrinsicWidth(), intrinsicHeight = rounded.getIntrinsicHeight();
        if (intrinsicWidth <= 0 || intrinsicHeight <= 0 || getWidth() <= 0 || getHeight() <= 0) return;
        float scale = Math.min((float) getWidth() / intrinsicWidth, (float) getHeight() / intrinsicHeight);
        if (scale > 0f) rounded.setCornerRadius(cornerRadius / scale);
    }

    private int implicitTargetSize() {
        int side = Math.max(getWidth(), getHeight());
        return Math.clamp(side > 0 ? side : dp(96), 32, 1024);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);

        if (aspectRatio > 0) {
            int width = getMeasuredWidth();
            int height = resolveSize((int) (width / aspectRatio), heightMeasureSpec);
            // Keep fixed badge/header dimensions authoritative when an image arrives.
            // Measure both image layers in the final frame without requesting another layout.
            super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
        }
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        isAttachedToWindow = true;

        // 添加滚动和绘制监听器
        ViewTreeObserver observer = getViewTreeObserver();
        observer.addOnScrollChangedListener(scrollListener);
        observer.addOnPreDrawListener(preDrawListener);

        // 检查是否需要加载待处理的图片
        checkVisibilityAndLoad();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        isAttachedToWindow = false;
        cancelLoad();
        clearImages();
        pendingUrl = currentURLString;
        hasLoadedImage = false;

        // 移除监听器
        ViewTreeObserver observer = getViewTreeObserver();
        observer.removeOnScrollChangedListener(scrollListener);
        observer.removeOnPreDrawListener(preDrawListener);
    }

    @Override
    protected void onVisibilityChanged(@NonNull View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE) {
            checkVisibilityAndLoad();
        }
    }

    /**
     * 检查 View 是否在可见区域内,如果是则加载待处理的图片
     */
    private void checkVisibilityAndLoad() {
        if (!isAttachedToWindow || hasLoadedImage || pendingUrl == null) {
            return;
        }

        if (isVisibleInScrollContainer()) {
            // View 现在可见,开始加载图片
            String urlToLoad = pendingUrl;
            pendingUrl = null;
            hasLoadedImage = true;
            actuallyLoadUrl(urlToLoad);
        }
    }

    /**
     * 检查 View 是否在滚动容器的可见区域内
     */
    private boolean isVisibleInScrollContainer() {
        if (getVisibility() != VISIBLE) {
            return false;
        }

        if (getWidth() == 0 || getHeight() == 0) {
            return false;
        }

        // 获取 View 在窗口中的位置
        int[] location = new int[2];
        getLocationInWindow(location);
        int viewTop = location[1];
        int viewBottom = viewTop + getHeight();

        // 获取根 View 的高度作为可见区域
        View rootView = getRootView();
        if (rootView == null) {
            return true; // 如果没有根 View,假设可见
        }

        int screenHeight = rootView.getHeight();

        // 检查 View 是否与可见区域有交集
        return viewBottom > -detectBorder && viewTop < screenHeight + detectBorder;
    }

    /**
     * 公开的加载方法,设置待加载的 URL
     */
    public void loadUrl(String urlString) { loadUrl(urlString, 0, 0); }

    public void loadUrl(String urlString, int targetWidth, int targetHeight) {
        if (targetWidth < 0 || targetHeight < 0 || (targetWidth == 0) != (targetHeight == 0))
            throw new IllegalArgumentException("Invalid artwork target dimensions");
        if (urlString == null || urlString.isBlank()) urlString = ImageUtils.coverPlaceholder();
        if (java.util.Objects.equals(urlString, currentURLString) && targetWidth == loadTargetWidth
                && targetHeight == loadTargetHeight && hasLoadedImage && !loadFailed) return;
        loadFailed = false;
        loadTargetWidth = targetWidth; loadTargetHeight = targetHeight;
        cancelLoad();
        if (autoSquareCrop) applySquareCrop(isBilibiliImage(urlString));
        currentURLString = urlString;
        pendingUrl = urlString;
        hasLoadedImage = false;

        // 如果已经可见,立即加载
        if (isAttachedToWindow && isVisibleInScrollContainer()) {
            checkVisibilityAndLoad();
        }
    }

    /**
     * 实际执行加载的方法
     */
    private void actuallyLoadUrl(String urlString) {
        effectiveLoadW = loadTargetWidth > 0 ? loadTargetWidth : implicitTargetSize();
        effectiveLoadH = loadTargetHeight > 0 ? loadTargetHeight : effectiveLoadW;
        UiImageCache.Texture cached = UiImageCache.reuseTexture(urlString, squareCrop, effectiveLoadW, effectiveLoadH);
        if (cached != null) {
            setLoading(false);
            errorLayout.setVisibility(GONE);
            createDrawable(cached, urlString);
            return;
        }
        setLoading(true);
        errorLayout.setVisibility(GONE);

        if (urlString.startsWith("data:")) {
            loadBase64Image(urlString);
        } else {
            loadNetworkImage(urlString);
        }
    }

    private void loadBase64Image(String source) { loadImage(source); }
    private void loadNetworkImage(String source) { loadImage(source); }

    private void loadImage(String source) {
        long ticket = publication.current();
        pendingThumbnail = ImageUtils.loadBitmap(source, effectiveLoadW, effectiveLoadH, squareCrop);
        pendingThumbnail.whenComplete((data, error) -> publication.complete(ticket, data, error, false, bitmap -> {
            pendingThumbnail = null;
            if (!isAttachedToWindow || ClientGraphicsResources.isUiStopped()) return;
            if (bitmap == null) throw new IllegalStateException("Missing image pixels");
            // A second view may have completed the same single-flight decode first.
            UiImageCache.Texture cached = UiImageCache.reuseTexture(source, squareCrop, effectiveLoadW, effectiveLoadH);
            if (cached == null) {
                Image image = createTexture(bitmap);
                if (image == null) return;
                cached = UiImageCache.storeTexture(source, squareCrop, image);
            }
            createDrawable(cached, source);
        }, problem -> {
            pendingThumbnail = null;
            if (isAttachedToWindow) showError(I18n.get(MusicHud.MOD_ID + ".button.loadingError"));
        }));
    }

    private void createDrawable(UiImageCache.Texture texture, String urlString) {
        if (!urlString.equals(currentURLString) || !isAttachedToWindow) return;
        Image image = texture.image();
        float ratio = (float) image.getWidth() / image.getHeight();
        setAspectRatio(squareCrop ? 1.0f : ratio);

        // Verification images must preserve every pixel. RoundedImageDrawable in the
        // supported ModernUI versions initializes a square source rectangle, even for
        // rectangular images; its zero-radius path therefore clips wide challenges.
        if (!circular && cornerRadius == 0) {
            var drawable = ClientGraphicsResources.createPlainDrawable(getContext().getResources(), image);
            drawable.setFilter(indi.mopelotus.musichud.client.utils.image.ImageSampling.useFilter(
                    ImageUtils.isPixelArt(urlString), image.getWidth(), image.getHeight(), getWidth(), getHeight()));
            setImageWithAnimation(drawable, texture);
            return;
        }

        RoundedImageDrawable drawable = ClientGraphicsResources.createRoundedDrawable(
                getContext().getResources(),
                image
        );
        drawable.setFilter(indi.mopelotus.musichud.client.utils.image.ImageSampling.useFilter(
                ImageUtils.isPixelArt(urlString), image.getWidth(), image.getHeight(), getWidth(), getHeight()));

        if (circular) {
            drawable.setCircular(true);
            setImageWithAnimation(drawable, texture);
        } else {
            setImageWithAnimation(drawable, texture);
            applyCornerRadius(drawable);
        }
    }

    private Image createTexture(Bitmap bitmap) {
        if (!squareCrop || bitmap.getWidth() == bitmap.getHeight()) {
            return ClientGraphicsResources.createImage(bitmap);
        }
        int side = Math.min(bitmap.getWidth(), bitmap.getHeight());
        int left = (bitmap.getWidth() - side) / 2;
        int top = (bitmap.getHeight() - side) / 2;
        try (Bitmap cropped = indi.mopelotus.musichud.client.utils.image.ModernUiBitmapAdapter.crop(bitmap, left, top, side, side)) {
            return ClientGraphicsResources.createImage(cropped);
        }
    }

    private void setImageWithAnimation(icyllis.modernui.graphics.drawable.Drawable drawable, UiImageCache.Texture texture) {
        cancelAnimation();
        long ticket = publication.current();
        replaceImage(nextImageView, drawable, texture);
        progressRing.setVisibility(GONE);
        if (transitionDuration == 0) {
            ImageView old = imageView;
            imageView = nextImageView;
            nextImageView = old;
            imageView.setAlpha(1f);
            nextImageView.setAlpha(0f);
            replaceImage(nextImageView, null, null);
            return;
        }

        ObjectAnimator fadeOut = ObjectAnimator.ofFloat(imageView, View.ALPHA, 0f);
        ObjectAnimator fadeIn = ObjectAnimator.ofFloat(nextImageView, View.ALPHA, 1f);

        fadeOut.setDuration(transitionDuration);
        fadeIn.setDuration(transitionDuration);

        AnimatorSet animatorSet = activeAnimation = new AnimatorSet();
        animatorSet.playTogether(fadeOut, fadeIn);
        animatorSet.addListener(new AnimatorListener() {
            @Override
            public void onAnimationEnd(@NonNull Animator animation) {
                if (activeAnimation != animation || !publication.isCurrent(ticket)) return;
                activeAnimation = null;
                ImageView temp = imageView;
                imageView = nextImageView;
                nextImageView = temp;
                replaceImage(nextImageView, null, null);
            }
        });
        animatorSet.start();
    }

    private void showError(String message) {
        loadFailed = true;
        progressRing.setVisibility(GONE);
        Tooltip.attach(retryButton, message);
        errorLayout.setVisibility(VISIBLE);
    }

    public void clear() {
        cancelLoad();
        currentURLString = null;
        clearImages();
        progressRing.setVisibility(GONE);
        errorLayout.setVisibility(GONE);
        setLoading(false);
        imageView.setAlpha(0);
        nextImageView.setAlpha(0);

        // 清除延迟加载状态
        pendingUrl = null;
        hasLoadedImage = false;
    }

    public void setLoading(boolean loading) {
        if (loading) {
            progressRing.setVisibility(VISIBLE);
            errorLayout.setVisibility(GONE);
        } else {
            progressRing.setVisibility(GONE);
        }
    }

    public void setCircular(boolean circular) {
        this.circular = circular;
        if (imageView.getDrawable() instanceof RoundedImageDrawable roundedImageDrawable) {
            roundedImageDrawable.setCircular(circular);
            imageView.invalidate();
        }
        if (nextImageView.getDrawable() instanceof RoundedImageDrawable roundedImageDrawable) {
            roundedImageDrawable.setCircular(circular);
            nextImageView.invalidate();
        }
    }

    public void setSquareCrop(boolean squareCrop) {
        autoSquareCrop = false;
        applySquareCrop(squareCrop);
    }

    private void applySquareCrop(boolean squareCrop) {
        this.squareCrop = squareCrop;
        ImageView.ScaleType scaleType = squareCrop
                ? ImageView.ScaleType.CENTER_CROP : ImageView.ScaleType.FIT_CENTER;
        imageView.setScaleType(scaleType);
        nextImageView.setScaleType(scaleType);
        if (squareCrop) setAspectRatio(1.0f);
    }

    private static boolean isBilibiliImage(String value) {
        if (value == null) return false;
        String normalized = value.toLowerCase(java.util.Locale.ROOT);
        return normalized.contains(".hdslb.com/") || normalized.contains(".biliimg.com/");
    }

    private void replaceImage(ImageView target, icyllis.modernui.graphics.drawable.Drawable drawable, UiImageCache.Texture texture) {
        var previousDrawable = target.getDrawable();
        target.setImageDrawable(drawable);
        if (previousDrawable != drawable) ClientGraphicsResources.releaseDrawable(previousDrawable);
        UiImageCache.Texture previous = texture == null ? ownedImages.remove(target) : ownedImages.put(target, texture);
        if (previous != texture) {
            if (texture != null) texture.retain();
            if (previous != null) previous.release();
        }
    }

    private void clearImages() {
        replaceImage(imageView, null, null);
        replaceImage(nextImageView, null, null);
    }


    private void cancelAnimation() {
        AnimatorSet animation = activeAnimation;
        activeAnimation = null;
        if (animation != null) animation.cancel();
    }

    public void cancelLoad() {
        publication.next();
        // loadBitmap returns this view's dependent filter stage. The shared decode stays live.
        if (pendingThumbnail != null) {
            pendingThumbnail.cancel(false);
            pendingThumbnail = null;
        }
        pendingUrl = null;
        hasLoadedImage = false;
        cancelAnimation();
    }
}
