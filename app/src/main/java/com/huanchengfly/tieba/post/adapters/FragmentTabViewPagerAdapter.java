package com.huanchengfly.tieba.post.adapters;

import android.view.ViewGroup;

import androidx.annotation.NonNull;
import androidx.fragment.app.Fragment;
import androidx.fragment.app.FragmentManager;
import androidx.fragment.app.FragmentPagerAdapter;

import java.util.ArrayList;
import java.util.List;

public class FragmentTabViewPagerAdapter extends FragmentPagerAdapter {
    public Fragment currentFragment;
    public int currentFragmentPosition;
    private List<Fragment> fragments;
    private List<String> titles;

    public FragmentTabViewPagerAdapter(FragmentManager fm) {
        super(fm);
        fragments = new ArrayList<>();
        titles = new ArrayList<>();
    }

    @NonNull
    @Override
    public Object instantiateItem(@NonNull ViewGroup container, int position) {
        // FragmentManager may have restored a different instance after recreation.
        Fragment fragment = (Fragment) super.instantiateItem(container, position);
        fragments.set(position, fragment);
        return fragment;
    }

    @Override
    public Fragment getItem(int position) {
        currentFragmentPosition = position;
        currentFragment = fragments.get(position);
        return fragments.get(position);
    }

    public Fragment getCurrentFragment() {
        return currentFragment;
    }

    public int getCurrentFragmentPosition() {
        return currentFragmentPosition;
    }

    @Override
    public int getCount() {
        return fragments.size();
    }

    public void addFragment(Fragment fragment, String title) {
        fragments.add(fragment);
        titles.add(title);
        notifyDataSetChanged();
    }

    public void clear() {
        fragments = new ArrayList<>();
        titles = new ArrayList<>();
        notifyDataSetChanged();
    }

    public List<Fragment> getFragments() {
        return fragments;
    }

    @Override
    public CharSequence getPageTitle(int position) {
        return titles.get(position);
    }
}
