package com.czz.dsh_app.activity;

import android.content.res.Configuration;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.viewbinding.ViewBinding;

public abstract class BaseActivity<T extends ViewBinding> extends AppCompatActivity {

    protected T binding;

    @Override
    protected void onCreate(@Nullable Bundle savedInstanceState) {
        enableEdgeToEdge();
        super.onCreate(savedInstanceState);
        binding = inflateBinding();
        setContentView(binding.getRoot());
        initView();
        initData();
        initListener();
        loadData();
    }

    /**
     * 创建当前页面的 ViewBinding，只做 inflate，不做初始化。
     */
    protected abstract T inflateBinding();

    /**
     * 初始化视图：适配器、布局参数等。
     */
    protected void initView() {
    }

    /**
     * 初始化数据：读取 Intent、恢复状态等。
     */
    protected void initData() {
    }

    /**
     * 注册监听：点击、文本变化、系统回调等。
     */
    protected void initListener() {
    }

    /**
     * 加载数据：网络、数据库等异步入口。
     */
    protected void loadData() {
    }

    /**
     * 给根布局统一追加系统栏与输入法内边距；每个 View 只调用一次。
     * RecyclerView 等需要自行设置 clipToPadding=false。
     */
    protected void applySystemBarInsets(View view) {
        final int initialLeft = view.getPaddingLeft();
        final int initialTop = view.getPaddingTop();
        final int initialRight = view.getPaddingRight();
        final int initialBottom = view.getPaddingBottom();

        ViewCompat.setOnApplyWindowInsetsListener(view, (v, insets) -> {
            Insets bars = insets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout()
                            | WindowInsetsCompat.Type.ime());
            v.setPadding(
                    initialLeft + bars.left,
                    initialTop + bars.top,
                    initialRight + bars.right,
                    initialBottom + bars.bottom);
            return insets;
        });
        ViewCompat.requestApplyInsets(view);
    }

    /**
     * 启用 edge-to-edge：内容延伸到系统栏下方，并跟随主题设置图标深浅。
     */
    @SuppressWarnings("deprecation")
    private void enableEdgeToEdge() {
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);

        // API 35 起系统强制 edge-to-edge，透明色设置不再生效。
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            getWindow().setStatusBarColor(Color.TRANSPARENT);
            getWindow().setNavigationBarColor(Color.TRANSPARENT);
        }

        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        boolean isLightTheme = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) != Configuration.UI_MODE_NIGHT_YES;
        controller.setAppearanceLightStatusBars(isLightTheme);
        controller.setAppearanceLightNavigationBars(isLightTheme);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        binding = null;
    }
}
