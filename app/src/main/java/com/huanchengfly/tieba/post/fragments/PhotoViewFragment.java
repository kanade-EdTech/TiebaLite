package com.huanchengfly.tieba.post.fragments;

import android.content.DialogInterface;
import android.graphics.BitmapFactory;
import android.graphics.PointF;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.AsyncTask;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.core.widget.ContentLoadingProgressBar;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.resource.bitmap.DownsampleStrategy;
import com.bumptech.glide.load.resource.gif.GifDrawable;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.CustomViewTarget;
import com.bumptech.glide.request.target.DrawableImageViewTarget;
import com.bumptech.glide.request.transition.Transition;
import com.bumptech.glide.signature.ObjectKey;
import com.davemorrissey.labs.subscaleview.ImageSource;
import com.davemorrissey.labs.subscaleview.ImageViewState;
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView;
import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.models.PhotoViewBean;
import com.huanchengfly.tieba.post.utils.DialogUtil;
import com.huanchengfly.tieba.post.utils.ImageUtil;
import com.huanchengfly.tieba.post.widgets.MyPhotoView;

import java.io.File;

import butterknife.BindView;

public class PhotoViewFragment extends BaseFragment {
    public static final String TAG = PhotoViewFragment.class.getSimpleName();
    private static final String ARG_INFO = "info";
    private RequestOptions requestOptions = new RequestOptions()
            .skipMemoryCache(true).downsample(DownsampleStrategy.CENTER_INSIDE);
    private int generation;
    @BindView(R.id.photo_view)
    public MyPhotoView myPhotoView;
    @BindView(R.id.scale_image_view)
    public SubsamplingScaleImageView scaleImageView;
    @BindView(R.id.progressbar)
    public ContentLoadingProgressBar progressBar;
    @BindView(R.id.photo_retry)
    View retry;
    private PhotoViewBean photoViewBean;

    public PhotoViewFragment() {
    }

    public static PhotoViewFragment newInstance(PhotoViewBean photoViewBean) {
        PhotoViewFragment fragment = new PhotoViewFragment();
        Bundle args = new Bundle();
        args.putParcelable(ARG_INFO, photoViewBean);
        fragment.setArguments(args);
        return fragment;
    }

    public PhotoViewBean getPhotoViewBean() {
        return photoViewBean;
    }

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (getArguments() != null) {
            photoViewBean = getArguments().getParcelable(ARG_INFO);
        }
    }

    @Override
    int getLayoutId() {
        return R.layout.fragment_photo_view;
    }

    @Override
    public void onViewCreated(@NonNull View view, @Nullable Bundle savedInstanceState) {
        super.onViewCreated(view, savedInstanceState);
        retry.setOnClickListener(v -> {
            // A failed decode may still have written a corrupt response to Glide's data cache.
            requestOptions = requestOptions.signature(new ObjectKey(System.nanoTime()));
            loadPicture();
        });
        myPhotoView.enable();
        myPhotoView.setOnDispatchTouchEvent(event -> showBottomBar(true));
        myPhotoView.setOnPhotoErrorListener(error -> {
            int failed = generation;
            myPhotoView.post(() -> {
                if (!active(failed)) return;
                if (photoViewBean.isGif()) showFailure();
                else loadTiles(++generation);
            });
        });
        View.OnLongClickListener menu = v -> {
            showBottomBar(false);
            openDialog(photoViewBean);
            return true;
        };
        View.OnClickListener close = v -> {
            if (getActivity() != null) getActivity().finish();
        };
        myPhotoView.setOnLongClickListener(menu);
        scaleImageView.setOnLongClickListener(menu);
        myPhotoView.setOnClickListener(close);
        scaleImageView.setOnClickListener(close);
        scaleImageView.setMaxTileSize(1024);
        loadPicture();
    }

    private boolean active(int request) {
        return request == generation && getView() != null && canLoad();
    }

    private void loadPicture() {
        if (!canLoad()) return;
        retry.setVisibility(View.GONE);
        progressBar.setVisibility(View.VISIBLE);
        int request = ++generation;
        if (photoViewBean.isLongPic() && !photoViewBean.isGif()) loadTiles(request);
        else loadDrawable(photoViewBean.getOriginUrl(), request);
    }

    private void showFailure() {
        retry.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.GONE);
    }

    private void showBottomBar(boolean autoHide) {
        if (getAttachContext() instanceof OnChangeBottomBarVisibilityListener) {
            ((OnChangeBottomBarVisibilityListener) getAttachContext()).onShow(autoHide);
        }
    }

    private void loadDrawable(Object source, int request) {
        myPhotoView.setVisibility(View.VISIBLE);
        scaleImageView.setVisibility(View.GONE);
        Glide.with(this).load(source).apply(requestOptions)
                .into(new DrawableImageViewTarget(myPhotoView) {
                    @Override
                    public void onLoadFailed(@Nullable Drawable errorDrawable) {
                        if (!active(request)) return;
                        super.onLoadFailed(errorDrawable);
                        showFailure();
                    }

                    @Override
                    public void onResourceReady(@NonNull Drawable resource, @Nullable Transition<? super Drawable> transition) {
                        if (!active(request)) return;
                        super.onResourceReady(resource, transition);
                        progressBar.setVisibility(View.GONE);
                        if (resource instanceof GifDrawable) {
                            photoViewBean.setGif(true);
                            if (!isResumed()) ((GifDrawable) resource).stop();
                        }
                    }

                    @Override
                    public void onStart() {
                        if (isResumed()) super.onStart();
                    }
                });
    }

    // ViewPager2 keeps adjacent fragments STARTED. Animate only the selected page.
    @Override
    public void onResume() {
        super.onResume();
        Drawable drawable = myPhotoView.getDrawable();
        if (drawable instanceof GifDrawable) ((GifDrawable) drawable).start();
    }

    @Override
    public void onPause() {
        Drawable drawable = myPhotoView.getDrawable();
        if (drawable instanceof GifDrawable) ((GifDrawable) drawable).stop();
        super.onPause();
    }

    private void loadTiles(int request) {
        Glide.with(this).clear(myPhotoView);
        myPhotoView.setVisibility(View.GONE);
        scaleImageView.setVisibility(View.VISIBLE);
        progressBar.setVisibility(View.VISIBLE);
        Glide.with(this).downloadOnly().load(photoViewBean.getOriginUrl()).apply(requestOptions)
                .into(new CustomViewTarget<SubsamplingScaleImageView, File>(scaleImageView) {
                    @Override
                    public void onLoadFailed(@Nullable Drawable errorDrawable) {
                        if (active(request)) showFailure();
                    }

                    @Override
                    public void onResourceReady(@NonNull File file, @Nullable Transition<? super File> transition) {
                        if (!active(request)) return;
                        SubsamplingScaleImageView image = scaleImageView;
                        AsyncTask.THREAD_POOL_EXECUTOR.execute(() -> {
                            BitmapFactory.Options info = new BitmapFactory.Options();
                            info.inJustDecodeBounds = true;
                            BitmapFactory.decodeFile(file.getPath(), info);
                            image.post(() -> {
                                if (!active(request)) return;
                                if (info.outWidth <= 0 || info.outHeight <= 0) {
                                    showFailure();
                                } else if ("image/gif".equals(info.outMimeType)) {
                                    // A GIF sometimes arrives as a long JPEG with no format flag.
                                    loadDrawable(file, request);
                                } else {
                                    showTiles(file, info.outWidth, request);
                                }
                            });
                        });
                    }

                    @Override
                    protected void onResourceCleared(@Nullable Drawable placeholder) {
                        getView().setOnImageEventListener(null);
                        getView().recycle();
                    }
                });
    }

    private void showTiles(File file, int width, int request) {
        scaleImageView.setOnImageEventListener(new SubsamplingScaleImageView.DefaultOnImageEventListener() {
            @Override
            public void onImageLoaded() {
                if (active(request)) progressBar.setVisibility(View.GONE);
            }

            @Override
            public void onImageLoadError(Exception error) {
                if (active(request)) showFailure();
            }

            @Override
            public void onTileLoadError(Exception error) {
                if (active(request)) showFailure();
            }
        });
        float scale = (float) scaleImageView.getWidth() / width;
        scaleImageView.setImage(ImageSource.uri(Uri.fromFile(file)).tilingEnabled(),
                new ImageViewState(scale, new PointF(0, 0), 0));
    }

    @Override
    public void onDestroyView() {
        generation++;
        Glide.with(this).clear(myPhotoView);
        Glide.with(this).clear(scaleImageView);
        super.onDestroyView();
    }

    private boolean canLoad() {
        return getActivity() != null && !getActivity().isDestroyed() && !getActivity().isFinishing();
    }

    private void openDialog(PhotoViewBean photoViewBean) {
        if (!canLoad()) {
            return;
        }
        final String[] strArray = new String[]{getAttachContext().getString(R.string.menu_save_photo)};
        DialogUtil.build(getAttachContext())
                .setItems(strArray, (DialogInterface dialog, int which) -> {
                    switch (which) {
                        case 0:
                            ImageUtil.download(getAttachContext(), photoViewBean.getOriginUrl(), photoViewBean.isGif());
                            break;
                    }
                })
                .create()
                .show();
    }

    public interface OnChangeBottomBarVisibilityListener {
        void onShow(boolean autoHide);

        void onHide();
    }
}
