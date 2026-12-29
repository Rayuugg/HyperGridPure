package com.custom.hypergridpure;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Instrumentation;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.IBinder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!"com.miui.home".equals(lpparam.packageName)) return;

        XposedBridge.log("HyperGridPure v3.2: 通用底层注入成功");
        hookUniversalActivityJump();
        hookUniversalIconAndEdge();
    }

    // 1. 底层拦截所有 Activity 启动：无论桌面怎么混淆，跳转智能助理商城必经 Instrumentation.execStartActivity
    private void hookUniversalActivityJump() {
        try {
            XposedHelpers.findAndHookMethod(
                Instrumentation.class,
                "execStartActivity",
                Context.class, IBinder.class, IBinder.class, Activity.class,
                Intent.class, int.class, Bundle.class,
                new XC_MethodHook() {
                    @Override
                    protected void beforeHookedMethod(MethodHookParam param) {
                        Intent intent = (Intent) param.args[4];
                        if (intent == null) return;

                        ComponentName comp = intent.getComponent();
                        String pkg = intent.getPackage();
                        String data = intent.getDataString();
                        String action = intent.getAction();

                        boolean isPicker = (comp != null && "com.miui.personalassistant".equals(comp.getPackageName()))
                                || "com.miui.personalassistant".equals(pkg)
                                || (data != null && data.contains("widget"))
                                || (action != null && action.contains("PICK_WIDGET"));

                        if (isPicker) {
                            XposedBridge.log("HyperGridPure: 拦截到小部件跳转，弹出原生列表");
                            // 替换为空 Intent 阻止跳转白屏商城
                            param.setResult(null);
                            Object target = param.args[3];
                            if (target instanceof Activity) {
                                Activity launcher = (Activity) target;
                                launcher.runOnUiThread(() -> showNativeWidgetChooser(launcher));
                            }
                        }
                    }
                }
            );
        } catch (Throwable t) {
            XposedBridge.log("HyperGridPure execStartActivity Hook 失败: " + t.getMessage());
        }
    }

    // 2. 底层拦截 View 布局边距与图标容器缩放（解决图标变小、没有靠边）
    private void hookUniversalIconAndEdge() {
        try {
            // 压缩所有横向桌面容器的左右外边距，让两侧图标紧贴屏幕边缘
            XposedHelpers.findAndHookMethod(View.class, "setPadding", int.class, int.class, int.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    View view = (View) param.thisObject;
                    String clsName = view.getClass().getName();
                    if (clsName.contains("CellLayout") || clsName.contains("Workspace")) {
                        int left = (int) param.args[0];
                        int right = (int) param.args[2];
                        if (left > 16) param.args[0] = 8;
                        if (right > 16) param.args[2] = 8;
                    }
                }
            });

            // 放大桌面图标的绘制缩放比例（抵消 5 列格子变窄导致的图标缩小）
            XposedHelpers.findAndHookMethod(View.class, "setScaleX", float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    View view = (View) param.thisObject;
                    String clsName = view.getClass().getName();
                    if (clsName.contains("Icon") && !clsName.contains("Widget")) {
                        float scale = (float) param.args[0];
                        if (scale > 0.5f && scale < 0.85f) {
                            param.args[0] = 0.96f;
                        }
                    }
                }
            });

            XposedHelpers.findAndHookMethod(View.class, "setScaleY", float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    View view = (View) param.thisObject;
                    String clsName = view.getClass().getName();
                    if (clsName.contains("Icon") && !clsName.contains("Widget")) {
                        float scale = (float) param.args[0];
                        if (scale > 0.5f && scale < 0.85f) {
                            param.args[0] = 0.96f;
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    // 原生全本地小部件选择器弹窗
    private void showNativeWidgetChooser(final Activity activity) {
        try {
            AppWidgetManager awm = AppWidgetManager.getInstance(activity);
            final List<AppWidgetProviderInfo> providers = awm.getInstalledProviders();
            PackageManager pm = activity.getPackageManager();

            final List<String> labels = new ArrayList<>();
            final List<Drawable> icons = new ArrayList<>();
            for (AppWidgetProviderInfo info : providers) {
                String appName = "";
                try {
                    appName = pm.getApplicationLabel(pm.getApplicationInfo(info.provider.getPackageName(), 0)).toString() + " - ";
                } catch (Throwable ignored) {}
                labels.add(appName + info.loadLabel(pm));
                Drawable d = info.loadPreviewImage(activity, 0);
                if (d == null) d = info.loadIcon(activity, 0);
                icons.add(d);
            }

            ArrayAdapter<String> adapter = new ArrayAdapter<String>(activity, android.R.layout.simple_list_item_1, labels) {
                @Override
                public View getView(int position, View convertView, ViewGroup parent) {
                    LinearLayout row = new LinearLayout(activity);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setPadding(36, 24, 36, 24);

                    ImageView iv = new ImageView(activity);
                    iv.setLayoutParams(new LinearLayout.LayoutParams(96, 96));
                    if (icons.get(position) != null) iv.setImageDrawable(icons.get(position));

                    TextView tv = new TextView(activity);
                    tv.setText(labels.get(position));
                    tv.setTextSize(15);
                    tv.setPadding(28, 16, 16, 16);

                    row.addView(iv);
                    row.addView(tv);
                    return row;
                }
            };

            new AlertDialog.Builder(activity)
                .setTitle("选择本地小部件 (" + providers.size() + ")")
                .setAdapter(adapter, (dialog, which) -> {
                    AppWidgetProviderInfo selected = providers.get(which);
                    try {
                        Intent bindIntent = new Intent(AppWidgetManager.ACTION_APPWIDGET_BIND);
                        AppWidgetHost host = new AppWidgetHost(activity, 1024);
                        int widgetId = host.allocateAppWidgetId();
                        bindIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId);
                        bindIntent.putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, selected.provider);
                        activity.startActivityForResult(bindIntent, 11);
                    } catch (Throwable t) {
                        XposedBridge.log("HyperGridPure 添加小部件异常: " + t.getMessage());
                    }
                })
                .setNegativeButton("取消", null)
                .show();
        } catch (Throwable e) {
            XposedBridge.log("HyperGridPure 弹窗异常: " + e.getMessage());
        }
    }
}
