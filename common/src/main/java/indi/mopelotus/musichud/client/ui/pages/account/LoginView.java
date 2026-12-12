package indi.mopelotus.musichud.client.ui.pages.account;

import icyllis.modernui.animation.MotionEasingUtils;
import icyllis.modernui.animation.ObjectAnimator;
import icyllis.modernui.core.Context;
import icyllis.modernui.view.OneShotPreDrawListener;
import icyllis.modernui.mc.MuiModApi;
import icyllis.modernui.mc.ui.ClampingScrollView;
import icyllis.modernui.view.Gravity;
import icyllis.modernui.view.MeasureSpec;
import icyllis.modernui.text.TextPaint;
import indi.mopelotus.musichud.client.ui.components.SegmentedBar;
import icyllis.modernui.view.View;
import icyllis.modernui.view.ViewGroup;
import icyllis.modernui.widget.*;
import indi.mopelotus.musichud.MusicHud;
import indi.mopelotus.musichud.client.services.tuneweave.TuneWeaveClientService;
import indi.mopelotus.musichud.client.ui.CallbackGeneration;
import indi.mopelotus.musichud.client.ui.Theme;
import indi.mopelotus.musichud.client.ui.components.PlatformSelector;
import indi.mopelotus.musichud.server.api.tuneweave.TuneWeavePlatform;
import lombok.Getter;
import lombok.NonNull;
import net.minecraft.client.resources.language.I18n;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import static icyllis.modernui.view.ViewGroup.LayoutParams.*;

public class LoginView extends LinearLayout implements ILoginView {
    @Getter private static LoginView instance;
    @Getter private final ViewPager pager;
    private final TextView platformName;
    private final HorizontalScrollView tabRail;
    private SegmentedBar tabs;
    private ObjectAnimator entry;
    private final TextView status;
    private final TuneWeaveClientService tuneWeave = TuneWeaveClientService.getInstance();
    private final CallbackGeneration callbacks = new CallbackGeneration();
    private TuneWeavePlatform platform;
    private List<LoginFeaturePolicy.LoginMethod> methods = List.of();
    private ILoginView[] loginViews = new ILoginView[0];

    public LoginView(Context context) { this(context, true); }
    public LoginView(Context context, boolean showPlatforms) {
        super(context); instance = this; platform = tuneWeave.defaultPlatform();
        setOrientation(VERTICAL);
        setGravity(Gravity.CENTER_HORIZONTAL);
        AccountChrome.panel(this, 18);
        platformName = new TextView(context);
        platformName.setTextSize(Theme.TEXT_SIZE_LARGER);
        platformName.setTextColor(Theme.EMPHASIZE_TEXT_COLOR);
        platformName.setTextStyle(TextPaint.BOLD);
        platformName.setGravity(Gravity.CENTER);
        addView(platformName, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        if (showPlatforms) {
            var platforms = AccountChrome.platformRail(platformSelector());
            var platformParams = new LayoutParams(WRAP_CONTENT, WRAP_CONTENT);
            platformParams.setMargins(0, dp(10), 0, 0);
            addView(platforms, platformParams);
        }
        TextView description = new TextView(context);
        description.setText(I18n.get(MusicHud.MOD_ID + ".text.login.description"));
        description.setTextSize(Theme.TEXT_SIZE_NORMAL);
        description.setTextColor(Theme.SECONDARY_TEXT_COLOR);
        description.setGravity(Gravity.CENTER);
        description.setPadding(dp(6), dp(10), dp(6), dp(8));
        addView(description, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));

        status = new TextView(context);
        status.setTextColor(Theme.PRIMARY_COLOR);
        status.setGravity(Gravity.CENTER);
        status.setPadding(dp(12), dp(12), dp(12), dp(12));
        status.setOnClickListener(v -> loadMethods());
        addView(status, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        tabRail = new HorizontalScrollView(context);
        tabRail.setHorizontalScrollBarEnabled(false);
        AccountChrome.panel(tabRail, 2);
        addView(tabRail, new LayoutParams(WRAP_CONTENT, WRAP_CONTENT));

        // The selected form determines the height. Large secondary challenges can still scroll.
        pager = new ViewPager(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                int limit = dp(460);
                super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(limit, MeasureSpec.EXACTLY));
                int position = getCurrentItem();
                if (position < loginViews.length && loginViews[position] instanceof View form) {
                    int height = Math.clamp(form.getMeasuredHeight(), dp(48), limit);
                    if (height != limit) super.onMeasure(widthSpec, MeasureSpec.makeMeasureSpec(height, MeasureSpec.EXACTLY));
                }
            }
        };
        pager.setFocusableInTouchMode(true);
        pager.setKeyboardNavigationCluster(true);
        addView(pager, new LayoutParams(MATCH_PARENT, WRAP_CONTENT));
        pager.addOnPageChangeListener(new ViewPager.OnPageChangeListener() {
            @Override public void onPageScrolled(int position, float offset, int pixels) {}
            @Override public void onPageScrollStateChanged(int state) {}
            @Override public void onPageSelected(int position) {
                if (tabs != null && position < methods.size()) tabs.setSelectedIndex(position, true);
                pager.requestLayout();
                for (int i = 0; i < loginViews.length; i++)
                    if (i != position && loginViews[i] != null) loginViews[i].reset();
            }
        });
        addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override public void onViewAttachedToWindow(View v) { instance = LoginView.this; loadMethods(); }
            @Override public void onViewDetachedFromWindow(View v) {
                callbacks.next(); cancelEntry(); pager.setAdapter(null);
                if (instance == LoginView.this) instance = null;
            }
        });
    }
    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        int width = MeasureSpec.getMode(widthSpec) == MeasureSpec.UNSPECIFIED
                ? dp(448) : Math.min(dp(448), MeasureSpec.getSize(widthSpec));
        super.onMeasure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), heightSpec);
    }

    PlatformSelector platformSelector() {
        PlatformSelector selector = new PlatformSelector(getContext(), TuneWeavePlatform.values());
        selector.setSelectedPlatform(platform);
        selector.setOnPlatformSelectedListener(value -> {
            platform = value;
            tuneWeave.setDefaultPlatform(value);
            loadMethods();
        });
        return selector;
    }

    private void cancelEntry() {
        if (entry != null) {
            entry.cancel();
            entry = null;
            pager.setRotationY(0);
        }
    }

    private void loadMethods() {
        cancelEntry();
        long ticket = callbacks.next(); TuneWeavePlatform selected = platform;
        platformName.setText(I18n.get(MusicHud.MOD_ID + ".platform." + selected.apiName()));
        pager.setAdapter(null);
        pager.setVisibility(GONE);
        tabRail.removeAllViews();
        tabRail.setVisibility(GONE);
        tabs = null;
        methods = List.of();
        loginViews = new ILoginView[0];
        status.setVisibility(VISIBLE); status.setText(I18n.get(MusicHud.MOD_ID + ".text.loading"));
        var request = tuneWeave.prepareViewRequest(() -> tuneWeave.capabilities(selected));
        CompletableFuture.supplyAsync(request, MusicHud.EXECUTOR).whenComplete((caps, error) ->
            callbacks.post(MuiModApi::postToUiThread, ticket, () -> {
                if (!isAttachedToWindow() || selected != platform) return;
                if (error != null) { status.setText(I18n.get(MusicHud.MOD_ID + ".button.loadingError")); return; }
                methods = LoginFeaturePolicy.supportedMethods(selected, caps);
                loginViews = new ILoginView[methods.size()];
                if (methods.isEmpty()) { status.setText(I18n.get(MusicHud.MOD_ID + ".text.login.noSupportedMethod")); return; }
                status.setVisibility(GONE);
                Adapter adapter = new Adapter();
                tabs = new SegmentedBar(getContext());
                for (int i = 0; i < methods.size(); i++) {
                    String icon = switch (methods.get(i)) {
                        case QR_CODE -> "qr_code.png";
                        case DEVICE_CODE -> "smartphone.png";
                        case PASSWORD -> "lock.png";
                        case CREDENTIAL_IMPORT -> throw new IllegalStateException("Credential import has no login tab");
                    };
                    tabs.addItem(new SegmentedBar.Item(methods.get(i).name(), null,
                            AccountChrome.ICONS + icon, adapter.getPageTitle(i)));
                }
                tabs.setOnItemSelectedListener((key, index) -> pager.setCurrentItem(index, true));
                tabRail.addView(tabs, new FrameLayout.LayoutParams(WRAP_CONTENT, WRAP_CONTENT));
                tabRail.setVisibility(VISIBLE);
                pager.setAdapter(adapter);
                pager.setCurrentItem(0, false);
                pager.setVisibility(VISIBLE);
                OneShotPreDrawListener.add(pager, () -> {
                    if (!callbacks.isCurrent(ticket) || !isAttachedToWindow()) return;
                    entry = ObjectAnimator.ofFloat(pager, View.ROTATION_Y, pager.isLayoutRtl() ? -45 : 45, 0);
                    entry.setInterpolator(MotionEasingUtils.MOTION_EASING_EMPHASIZED);
                    entry.start();
                });
            }));
    }
    @Override public void reset() {
        int position = pager.getCurrentItem();
        if (position < loginViews.length && loginViews[position] != null) loginViews[position].reset();
    }
    @Override public void errorText(String message) {
        int position = pager.getCurrentItem();
        if (position < loginViews.length && loginViews[position] != null) loginViews[position].errorText(message);
    }
    private class Adapter extends PagerAdapter {
        @Override public int getCount() { return methods.size(); }
        @NonNull @Override public Object instantiateItem(@NonNull ViewGroup container, int position) {
            ClampingScrollView scroll = new ClampingScrollView(getContext());
            ILoginView form = switch (methods.get(position)) {
                case QR_CODE -> new QRLoginView(getContext());
                case PASSWORD -> new PhonePasswordLoginView(getContext());
                case DEVICE_CODE -> new PhoneCodeLoginView(getContext());
                case CREDENTIAL_IMPORT -> throw new IllegalStateException("Credential import has no login tab");
            };
            loginViews[position] = form;
            ((View) form).setPadding(dp(4), dp(12), dp(4), dp(4));
            FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(MATCH_PARENT, WRAP_CONTENT);
            params.gravity = Gravity.CENTER_HORIZONTAL;
            scroll.addView((View) form, params); container.addView(scroll); return scroll;
        }
        @Override public void destroyItem(@NonNull ViewGroup container, int position, @NonNull Object object) {
            container.removeView((View) object);
            if (position < loginViews.length) loginViews[position] = null;
        }
        @Override public boolean isViewFromObject(@NonNull View view, @NonNull Object object) { return view == object; }
        @Override public CharSequence getPageTitle(int position) {
            return I18n.get(MusicHud.MOD_ID + ".text.login.page." + switch (methods.get(position)) {
                case QR_CODE -> "qrCode"; case PASSWORD -> "password"; case DEVICE_CODE -> "deviceCode";
                case CREDENTIAL_IMPORT -> throw new IllegalStateException();
            });
        }
    }
}
