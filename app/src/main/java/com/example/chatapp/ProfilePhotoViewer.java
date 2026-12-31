package com.example.chatapp;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

final class ProfilePhotoViewer {
    static final class Photo {
        final String id;
        final String url;
        Photo(String id, String url) {
            this.id = id;
            this.url = url;
        }
    }

    interface Actions {
        void load(ImageView image, String url, java.util.function.Consumer<Boolean> finished);
        void delete(Photo photo);
        void select(Photo photo);
        void save(Photo photo);
    }

    private final Activity activity;
    private final FrameLayout header;
    private final View avatar;
    private final Actions actions;
    private final boolean own;
    private final List<Photo> photos = new ArrayList<>();
    private FrameLayout panel;
    private ValueAnimator animation;
    private int collapsedHeight;
    private int expandedHeight;
    private float progress;
    private FrameLayout.LayoutParams originalAvatarParams;
    private Drawable originalAvatarBackground;
    private Drawable originalHeaderBackground;
    private FrameLayout currentImageArea;
    private final GradientDrawable movingBackground = new GradientDrawable();
    private final Rect source = new Rect();
    private final Rect destination = new Rect();
    private int index;
    private boolean expanded;
    private boolean loading;
    private boolean loadFailed;
    private String primary;

    ProfilePhotoViewer(Activity activity, FrameLayout header, View avatar, boolean own, Actions actions) {
        this.activity = activity;
        this.header = header;
        this.avatar = avatar;
        this.own = own;
        this.actions = actions;
        avatar.setContentDescription("View profile photos");
        avatar.setOnClickListener(v -> toggle());
    }

    void update(String primary, List<Photo> uploaded, boolean loading, boolean loadFailed) {
        List<Photo> previous = new ArrayList<>(photos);
        String previousPrimary = this.primary;
        boolean previousLoading = this.loading;
        boolean previousFailure = this.loadFailed;
        String selected = index < photos.size() ? photos.get(index).url : null;
        this.primary = primary;
        this.loading = loading;
        this.loadFailed = loadFailed;
        photos.clear();
        if (primary != null && !primary.isEmpty()) {
            Photo main = new Photo(null, primary);
            for (Photo photo : uploaded) if (primary.equals(photo.url)) main = photo;
            photos.add(main);
        }
        for (Photo photo : uploaded) {
            if (photo.url != null && !photo.url.isEmpty() && !photo.url.equals(primary)) photos.add(photo);
        }
        index = 0;
        for (int i = 0; i < photos.size(); i++) if (photos.get(i).url.equals(selected)) index = i;
        boolean changed = !java.util.Objects.equals(previousPrimary, primary) || previousLoading != loading
                || previousFailure != loadFailed
                || previous.size() != photos.size();
        for (int i = 0; !changed && i < photos.size(); i++) {
            changed = !java.util.Objects.equals(previous.get(i).id, photos.get(i).id)
                    || !java.util.Objects.equals(previous.get(i).url, photos.get(i).url);
        }
        if (expanded && changed) render();
    }

    boolean collapse() {
        if (!expanded) return false;
        expanded = false;
        avatar.setVisibility(View.VISIBLE);
        avatar.bringToFront();
        transitionTo(0f);
        return true;
    }

    private void toggle() {
        if (expanded) {
            collapse();
            return;
        }
        if (panel != null) {
            expanded = true;
            avatar.setVisibility(View.VISIBLE);
            transitionTo(1f);
            return;
        }
        expanded = true;
        collapsedHeight = header.getLayoutParams().height;
        originalAvatarParams = new FrameLayout.LayoutParams((FrameLayout.LayoutParams) avatar.getLayoutParams());
        originalAvatarBackground = avatar.getBackground();
        originalHeaderBackground = header.getBackground();
        source.set(avatar.getLeft(), avatar.getTop(), avatar.getRight(), avatar.getBottom());
        int panelHeight = Math.min(dp(390), Math.max(dp(180),
                activity.getResources().getDisplayMetrics().heightPixels * 42 / 100));
        expandedHeight = collapsedHeight + Math.min(panelHeight, dp(240));
        destination.set(0, 0, header.getWidth(), expandedHeight);
        panel = new FrameLayout(activity);
        FrameLayout.LayoutParams params = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        // Include the status-bar inset so the photo fills the entire header.
        params.topMargin = -header.getPaddingTop();
        header.addView(panel, params);
        header.setBackground(new CurvedBackground(dp(56)));
        movingBackground.setColor(0xFF123D73);
        avatar.setBackground(movingBackground);
        avatar.bringToFront();
        render();
        panel.setAlpha(0f);
        transitionTo(1f);
    }

    private void transitionTo(float target) {
        if (animation != null) {
            animation.removeAllListeners();
            animation.cancel();
        }
        animation = ValueAnimator.ofFloat(progress, target);
        animation.setDuration(Math.max(100, (long) (320 * Math.abs(target - progress))));
        animation.addUpdateListener(value -> {
            progress = (float) value.getAnimatedValue();
            ViewGroup.LayoutParams params = header.getLayoutParams();
            params.height = interpolate(collapsedHeight, expandedHeight, progress);
            header.setLayoutParams(params);
            FrameLayout.LayoutParams avatarLayout = new FrameLayout.LayoutParams(
                    interpolate(source.width(), destination.width(), progress),
                    interpolate(source.height(), destination.height(), progress), Gravity.TOP | Gravity.LEFT);
            avatarLayout.leftMargin = interpolate(source.left, destination.left, progress) - header.getPaddingLeft();
            avatarLayout.topMargin = interpolate(source.top, destination.top, progress) - header.getPaddingTop();
            avatar.setLayoutParams(avatarLayout);
            movingBackground.setCornerRadius(interpolate(source.width() / 2, 0, progress));
            float viewerAlpha = Math.max(0f, (progress - .65f) / .35f);
            avatar.setAlpha(1f - viewerAlpha);
            if (panel != null) panel.setAlpha(viewerAlpha);
        });
        animation.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(android.animation.Animator animator) {
                if (target == 1f && expanded) {
                    avatar.setVisibility(View.INVISIBLE);
                } else if (target == 0f && !expanded) {
                    if (panel != null) header.removeView(panel);
                    panel = null;
                    avatar.setLayoutParams(originalAvatarParams);
                    avatar.setBackground(originalAvatarBackground);
                    header.setBackground(originalHeaderBackground);
                    avatar.setAlpha(1f);
                    avatar.setVisibility(View.VISIBLE);
                }
            }
        });
        animation.start();
    }

    private int interpolate(int start, int end, float fraction) {
        return Math.round(start + (end - start) * fraction);
    }

    private void render() {
        if (panel == null) return;
        panel.removeAllViews();
        FrameLayout content = new FrameLayout(activity);
        panel.addView(content, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout imageArea = new FrameLayout(activity);
        currentImageArea = imageArea;
        content.addView(imageArea, new FrameLayout.LayoutParams(-1, -1));
        if (photos.isEmpty()) {
            if (loading) imageArea.addView(new ProgressBar(activity), new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            else addLabel(imageArea, loadFailed ? "Photos unavailable" : "No profile photos");
        } else {
            Photo photo = photos.get(index);
            ImageView image = new ImageView(activity);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            image.setContentDescription("Profile photo " + (index + 1) + " of " + photos.size());
            imageArea.addView(image, new FrameLayout.LayoutParams(-1, -1));
            ProgressBar progress = new ProgressBar(activity);
            imageArea.addView(progress, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
            TextView error = addLabel(imageArea, "Photo unavailable");
            error.setVisibility(View.GONE);
            actions.load(image, photo.url, success -> {
                progress.setVisibility(View.GONE);
                if (!success) error.setVisibility(View.VISIBLE);
            });
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            imageArea.setOnTouchListener(new View.OnTouchListener() {
                float start;
                @Override public boolean onTouch(View v, MotionEvent event) {
                    if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                        start = event.getX();
                        return true;
                    }
                    if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                        float distance = event.getX() - start;
                        if (Math.abs(distance) > dp(40)) move(distance < 0 ? 1 : -1);
                        else v.performClick();
                        return true;
                    }
                    return true;
                }
            });
        }
        View topShade = new View(activity);
        topShade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x66000000, 0x00000000}));
        content.addView(topShade, new FrameLayout.LayoutParams(-1, dp(80), Gravity.TOP));
        View shade = new View(activity);
        shade.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0x00000000, 0x99000000}));
        content.addView(shade, new FrameLayout.LayoutParams(-1, dp(100), Gravity.BOTTOM));
        LinearLayout controls = new LinearLayout(activity);
        controls.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams controlsParams = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        controlsParams.bottomMargin = dp(42);
        content.addView(controls, controlsParams);
        if (photos.size() > 1) {
            button(controls, "‹", () -> move(-1));
            TextView count = new TextView(activity);
            count.setTextColor(0xFFFFFFFF);
            count.setText((index + 1) + " / " + photos.size());
            controls.addView(count);
            button(controls, "›", () -> move(1));
        }
        if (own && !photos.isEmpty()) {
            Photo photo = photos.get(index);
            if (!loading && !loadFailed && !photo.url.equals(primary)) button(controls, "Set as main", () -> actions.select(photo));
            button(controls, "Delete", () -> actions.delete(photo));
        }
        if (!photos.isEmpty()) {
            Photo photo = photos.get(index);
            button(controls, "Save", () -> actions.save(photo));
        }
        button(controls, "Close", this::collapse);
    }

    private TextView addLabel(FrameLayout area, String text) {
        TextView label = new TextView(activity);
        label.setTextColor(0xFFDCEBFF);
        label.setText(text);
        area.addView(label, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        return label;
    }

    private void button(LinearLayout parent, String text, Runnable action) {
        TextView button = new TextView(activity);
        button.setText(text);
        button.setTextColor(0xFFFFFFFF);
        button.setTextSize(13);
        button.setGravity(Gravity.CENTER);
        button.setMinHeight(dp(42));
        button.setPadding(dp(8), 0, dp(8), 0);
        android.util.TypedValue background = new android.util.TypedValue();
        activity.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, background, true);
        if (background.resourceId != 0) button.setBackgroundResource(background.resourceId);
        if ("‹".equals(text)) button.setContentDescription("Previous photo");
        if ("›".equals(text)) button.setContentDescription("Next photo");
        button.setOnClickListener(v -> action.run());
        parent.addView(button, new LinearLayout.LayoutParams(-2, -2));
    }

    private void move(int delta) {
        int next = index + delta;
        if (next < 0 || next >= photos.size()) return;
        index = next;
        render();
        if (currentImageArea != null) {
            currentImageArea.setTranslationX(delta > 0 ? header.getWidth() : -header.getWidth());
            currentImageArea.animate().translationX(0f).setDuration(240).start();
        }
    }

    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }

    private static final class CurvedBackground extends Drawable {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final int depth;
        CurvedBackground(int depth) { this.depth = depth; paint.setColor(0xFF123D73); }
        @Override public void draw(Canvas canvas) {
            float w = getBounds().width(), h = getBounds().height();
            path.reset();
            path.moveTo(0, 0);
            path.lineTo(w, 0);
            path.lineTo(w, h);
            path.cubicTo(w * .75f, h - depth, w * .25f, h - depth, 0, h);
            path.close();
            canvas.drawPath(path, paint);
        }
        @Override public void setAlpha(int alpha) { paint.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter filter) { paint.setColorFilter(filter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
