package com.huanchengfly.tieba.post.fragments;


import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.recyclerview.widget.ItemTouchHelper;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

import com.google.android.material.snackbar.Snackbar;
import com.huanchengfly.tieba.post.api.TiebaApi;
import com.huanchengfly.tieba.post.api.models.CommonResponse;
import com.huanchengfly.tieba.post.api.models.ThreadStoreBean;
import com.huanchengfly.tieba.post.reading.StoredThreadPages;
import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.adapters.ThreadStoreAdapter;
import com.huanchengfly.tieba.post.components.MyLinearLayoutManager;
import com.huanchengfly.tieba.post.components.dividers.RecycleViewDivider;
import com.huanchengfly.tieba.post.models.database.Account;
import com.huanchengfly.tieba.post.utils.AccountUtil;
import com.huanchengfly.tieba.post.utils.NavigationHelper;
import com.huanchengfly.tieba.post.utils.SharedPreferencesUtil;
import com.huanchengfly.tieba.post.utils.ThemeUtil;
import com.huanchengfly.tieba.post.utils.Util;

import org.jetbrains.annotations.NotNull;

import java.util.HashMap;
import java.util.Map;

import retrofit2.Call;
import retrofit2.Callback;
import retrofit2.Response;

public class ThreadStoreFragment extends BaseFragment {

    public NavigationHelper navigationHelper;
    private RecyclerView recyclerView;
    private ThreadStoreAdapter threadStoreAdapter;
    private SwipeRefreshLayout refreshLayout;
    private StoredThreadPages pages;
    private String owner;

    public ThreadStoreFragment() {
    }

    @Override
    public void onCreate(@Nullable Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        navigationHelper = NavigationHelper.newInstance(getAttachContext());
    }

    @Override
    int getLayoutId() {
        return R.layout.fragment_thread_store;
    }

    @NotNull
    @Override
    public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container,
                             Bundle savedInstanceState) {
        View contentView = super.onCreateView(inflater, container, savedInstanceState);
        refreshLayout = contentView.findViewById(R.id.thread_store_refresh_layout);
        ThemeUtil.setThemeForSwipeRefreshLayout(refreshLayout);
        recyclerView = contentView.findViewById(R.id.thread_store_recycler_view);
        recyclerView.setLayoutManager(new MyLinearLayoutManager(getAttachContext()));
        recyclerView.addItemDecoration(new RecycleViewDivider(getAttachContext(), LinearLayoutManager.VERTICAL, R.drawable.drawable_divider_1dp));
        threadStoreAdapter = new ThreadStoreAdapter(getAttachContext());
        threadStoreAdapter.setLoadingView(R.layout.layout_footer_loading);
        threadStoreAdapter.setLoadEndView(R.layout.layout_footer_loadend);
        threadStoreAdapter.setLoadFailedView(R.layout.layout_footer_load_failed);
        owner = AccountUtil.getUid(getAttachContext());
        pages = new StoredThreadPages(recyclerView, refreshLayout, threadStoreAdapter);
        refreshLayout.setOnRefreshListener(pages::refresh);
        threadStoreAdapter.openAutoLoadMore();
        threadStoreAdapter.setOnLoadMoreListener(pages::loadMore);
        threadStoreAdapter.setOnItemClickListener((viewHolder, threadStoreInfo, i) -> {
            if ("1".equals(threadStoreInfo.isDeleted())) {
                Toast.makeText(getAttachContext(), R.string.tip_store_deleted, Toast.LENGTH_SHORT).show();
                return;
            }
            Map<String, String> map = new HashMap<>();
            map.put("tid", threadStoreInfo.getThreadId());
            map.put("pid", threadStoreInfo.getMarkPid());
            map.put("seeLz", SharedPreferencesUtil.get(getAttachContext(), SharedPreferencesUtil.SP_SETTINGS).getBoolean("collect_thread_see_lz", true) ? "1" : "0");
            map.put("from", "collect");
            map.put("max_pid", threadStoreInfo.getMaxPid());
            navigationHelper.navigationByData(NavigationHelper.ACTION_THREAD, map);
        });
        ItemTouchHelper mItemTouchHelper = new ItemTouchHelper(new ItemTouchHelper.Callback() {
            @Override
            public void clearView(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                super.clearView(recyclerView, viewHolder);
                viewHolder.itemView.setBackgroundColor(Color.TRANSPARENT);
            }

            @Override
            public void onSelectedChanged(RecyclerView.ViewHolder viewHolder, int actionState) {
                super.onSelectedChanged(viewHolder, actionState);
                if (actionState == ItemTouchHelper.ACTION_STATE_SWIPE) {
                    viewHolder.itemView.setBackgroundColor(Util.getColorByAttr(getAttachContext(), R.attr.colorControlHighlight, R.color.transparent));
                }
            }

            @Override
            public int getMovementFlags(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder) {
                int position = viewHolder.getAdapterPosition();
                if (position < 0 || position >= threadStoreAdapter.getDataCount()) return 0;
                int dragFlags = 0, swiped = ItemTouchHelper.RIGHT | ItemTouchHelper.LEFT;
                return makeMovementFlags(dragFlags, swiped);
            }

            @Override
            public boolean onMove(@NonNull RecyclerView recyclerView, @NonNull RecyclerView.ViewHolder viewHolder, @NonNull RecyclerView.ViewHolder target) {
                return true;
            }

            @Override
            public void onSwiped(@NonNull RecyclerView.ViewHolder viewHolder, int direction) {
                int position = viewHolder.getAdapterPosition();
                if (position < 0 || position >= threadStoreAdapter.getDataCount()) return;
                String accountId = owner;
                ThreadStoreAdapter adapter = threadStoreAdapter;
                ThreadStoreBean.ThreadStoreInfo threadStoreInfo = threadStoreAdapter.getData(position);
                threadStoreAdapter.remove(position);
                Util.createSnackbar(recyclerView, R.string.toast_deleted, Snackbar.LENGTH_LONG)
                        .addCallback(new Snackbar.Callback() {
                            @Override
                            public void onDismissed(Snackbar snackbar, int event) {
                                if (event != DISMISS_EVENT_ACTION) {
                                    Account account = AccountUtil.getLoginInfo(getAttachContext());
                                    if (account == null || !TextUtils.equals(accountId, account.getUid())
                                            || TextUtils.isEmpty(account.getTbs())) {
                                        restore(accountId, adapter, threadStoreInfo, position, true);
                                        return;
                                    }
                                    TiebaApi.getInstance()
                                            .removeStore(threadStoreInfo.getThreadId(), account.getTbs())
                                            .enqueue(new Callback<CommonResponse>() {
                                                @Override
                                                public void onResponse(@NotNull Call<CommonResponse> call, @NotNull Response<CommonResponse> response) {
                                                    CommonResponse result = response.body();
                                                    if (!response.isSuccessful() || result == null || !Integer.valueOf(0).equals(result.getErrorCode())) {
                                                        restore(accountId, adapter, threadStoreInfo, position, true);
                                                    }
                                                }

                                                @Override
                                                public void onFailure(@NotNull Call<CommonResponse> call, @NotNull Throwable t) {
                                                    restore(accountId, adapter, threadStoreInfo, position, true);
                                                }
                                            });
                                }
                            }
                        }).setAction(R.string.button_undo, mView -> restore(accountId, adapter, threadStoreInfo, position, false)).show();
            }
        });
        mItemTouchHelper.attachToRecyclerView(recyclerView);
        recyclerView.setAdapter(threadStoreAdapter);
        pages.refresh();
        return contentView;
    }

    private void restore(String accountId, ThreadStoreAdapter adapter, ThreadStoreBean.ThreadStoreInfo item,
                         int position, boolean failed) {
        if (adapter != threadStoreAdapter || !isAdded() || !TextUtils.equals(accountId, owner)) return;
        for (ThreadStoreBean.ThreadStoreInfo existing : adapter.getAllData()) {
            if (item.getThreadId().equals(existing.getThreadId())) return;
        }
        adapter.insert(item, Math.min(position, adapter.getDataCount()));
        if (failed) Toast.makeText(getAttachContext(), R.string.store_remove_failed, Toast.LENGTH_SHORT).show();
    }

    @Override
    public void onResume() {
        super.onResume();
        String current = AccountUtil.getUid(getAttachContext());
        if (!TextUtils.equals(owner, current)) {
            owner = current;
            pages.clear();
            threadStoreAdapter.setNewData(java.util.Collections.emptyList());
            pages.refresh();
        }
    }

    @Override
    public void onDestroyView() {
        pages.clear();
        recyclerView.setAdapter(null);
        pages = null;
        threadStoreAdapter = null;
        recyclerView = null;
        refreshLayout = null;
        super.onDestroyView();
    }
}
