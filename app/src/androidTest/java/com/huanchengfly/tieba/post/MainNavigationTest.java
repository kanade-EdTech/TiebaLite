package com.huanchengfly.tieba.post;

import android.content.Context;
import android.view.Menu;
import android.view.View;

import androidx.appcompat.view.SupportMenuInflater;
import androidx.appcompat.widget.PopupMenu;
import androidx.test.core.app.ApplicationProvider;
import androidx.test.ext.junit.runners.AndroidJUnit4;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;

@RunWith(AndroidJUnit4.class)
public class MainNavigationTest {
    @Test
    public void mainNavigationHasExactlyHomeMessagesAndProfile() {
        Context context = ApplicationProvider.getApplicationContext();
        Menu menu = new PopupMenu(context, new View(context)).getMenu();
        new SupportMenuInflater(context).inflate(R.menu.navbar_main, menu);
        assertEquals(3, menu.size());
        int[] expected = {R.id.navbar_home, R.id.navbar_msg, R.id.navbar_user};
        for (int index = 0; index < expected.length; index++) {
            assertEquals(expected[index], menu.getItem(index).getItemId());
        }
    }
}
