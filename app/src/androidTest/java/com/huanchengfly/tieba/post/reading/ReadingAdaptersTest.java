package com.huanchengfly.tieba.post.reading;

import android.content.Context;
import android.view.ContextThemeWrapper;

import androidx.test.annotation.UiThreadTest;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import com.google.gson.Gson;
import com.huanchengfly.tieba.post.R;
import com.huanchengfly.tieba.post.adapters.ForumAdapter;
import com.huanchengfly.tieba.post.adapters.RecyclerFloorAdapter;
import com.huanchengfly.tieba.post.adapters.RecyclerThreadAdapter;
import com.huanchengfly.tieba.post.api.models.ForumPageBean;
import com.huanchengfly.tieba.post.api.models.SubFloorListBean;
import com.huanchengfly.tieba.post.api.models.ThreadContentBean;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

@RunWith(AndroidJUnit4.class)
public class ReadingAdaptersTest {
    private final Gson gson = new Gson();

    private Context context() {
        return new ContextThemeWrapper(ApplicationProvider.getApplicationContext(), R.style.AppTheme);
    }

    @Test @UiThreadTest
    public void pinnedThreadHasTheSameIdWithOrWithoutCategoryHeader() {
        ForumPageBean data = gson.fromJson("{forum:{name:'test'},thread_list:[" +
                "{tid:10001,is_top:1},{tid:10001},{id:10002},{tid:'bad'}]}", ForumPageBean.class);
        for (boolean good : new boolean[]{false, true}) {
            ForumAdapter adapter = new ForumAdapter(context(), good);
            adapter.setHasStableIds(true);
            adapter.setData(data);
            adapter.addData(data);
            int start = good ? 1 : 0;
            assertEquals(start, adapter.getReadingHeaders());
            assertEquals(2, adapter.getDataCount());
            assertEquals(10001L, adapter.getItemId(start));
            assertEquals(10002L, adapter.getItemId(start + 1));
            assertEquals(ForumAdapter.TYPE_THREAD_TOP, adapter.getItemViewType(start));
            assertNotEquals(10002L, adapter.getItemId(start + 2));
        }
    }

    @Test @UiThreadTest
    public void repeatedPostAndMissingContentDoNotDisplaceValidReplies() {
        RecyclerThreadAdapter adapter = new RecyclerThreadAdapter(context());
        ThreadContentBean page = gson.fromJson("{thread:{id:1},post_list:[" +
                "{id:21,floor:1,content:[{type:0,text:'abc'}]}," +
                "{id:22,floor:2,content:null},{id:23,floor:3,content:[{type:0,text:'def'}]}]}",
                ThreadContentBean.class);
        adapter.setData(page);
        adapter.addData(page);
        assertEquals(2, adapter.getDataCount());
        assertEquals("23", adapter.getData(1).getId());
    }

    @Test @UiThreadTest
    public void parentIsShownOnceAndResponseIsUnmodified() {
        RecyclerFloorAdapter adapter = new RecyclerFloorAdapter(context());
        SubFloorListBean page = gson.fromJson("{post:{id:1},subpost_list:[{id:3},{id:4}]}",
                SubFloorListBean.class);
        adapter.setData(page);
        adapter.setData(page);
        adapter.addData(page);
        assertEquals(2, page.getSubPostList().size());
        assertEquals(3, adapter.getDataCount());
        assertEquals("1", adapter.getData(0).getId());
        adapter.setData(gson.fromJson("{post:{id:8}}", SubFloorListBean.class));
        assertEquals(1, adapter.getDataCount());
    }
}
