package com.custom.hypergridpure;

import android.app.Activity;
import android.app.AlertDialog;
import android.appwidget.AppWidgetHost;
import android.appwidget.AppWidgetManager;
import android.appwidget.AppWidgetProviderInfo;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    // 图标缩放比例提升至 1.05f（抵消 5 列格子变窄带来的视觉缩小）
    private static final float TARGET_ICON_SCALE = 1.05f;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!"com.miui.home".equals(lpparam.packageName)) return;

        XposedBridge.log("HyperGridPure v3.1: 注入系统桌面");
        hookGridAndEdgeMargin(lpparam.classLoader);
        hookIconOriginalSize(lpparam.classLoader);
        hookWidgetAutoSpan(lpparam.classLoader);
        hookNativeWidgetDialog(lpparam.classLoader);
    }

    // 1. 锁定 5x7 网格，并压缩左右外边距让图标靠边显示
    private void hookGridAndEdgeMargin(ClassLoader classLoader) {
        String[] configClasses = {
            "com.miui.home.launcher.DeviceConfig",
            "com.miui.home.launcher.allapps.LauncherMode",
            "com.miui.home.launcher.common.GridConfig"
        };

        for (String clsName : configClasses) {
            try {
                Class<?> clazz = XposedHelpers.findClass(clsName, classLoader);
                for (Method m : clazz.getDeclaredMethods()) {
                    String name = m.getName();
                    if ((name.contains("CellCountX") || name.contains("Columns") || name.equals("getCountX"))
                            && m.getReturnType() == int.class && m.getParameterCount() == 0) {
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(5));
                    } else if ((name.contains("CellCountY") || name.contains("Rows") || name.equals("getCountY"))
                            && m.getReturnType() == int.class && m.getParameterCount() == 0) {
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(7));
                    } else if ((name.contains("WorkspaceSideMargin") || name.contains("CellLayoutPaddingLeft")
                            || name.contains("CellLayoutPaddingRight") || name.contains("ScreenPaddingLeft")
                            || name.contains("ScreenPaddingRight"))
                            && m.getReturnType() == int.class && m.getParameterCount() == 0) {
                        // 压缩左右留白至 12px，让两侧图标紧贴屏幕边缘
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(12));
                    }
                }
            } catch (Throwable ignored) {}
        }

        // 同时拦截 CellLayout 自身的左右 Padding 设置，防止运行时重新撑开边距
        try {
            Class<?> cellLayoutClass = XposedHelpers.findClass("com.miui.home.launcher.CellLayout", classLoader);
            XposedHelpers.findAndHookMethod(cellLayoutClass, "setPadding", int.class, int.class, int.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    int left = (int) param.args[0];
                    int right = (int) param.args[2];
                    if (left > 16) param.args[0] = 12;
                    if (right > 16) param.args[2] = 12;
                }
            });
        } catch (Throwable ignored) {}

        // 锁定数据库读取返回值
        try {
            Class<?> prefsClass = XposedHelpers.findClass("com.miui.home.launcher.common.PreferenceUtils", classLoader);
            XposedHelpers.findAndHookMethod(prefsClass, "getInt", String.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if ("pref_key_cell_x".equals(key)) param.setResult(5);
                    else if ("pref_key_cell_y".equals(key)) param.setResult(7);
                }
            });
            XposedHelpers.findAndHookMethod(prefsClass, "getString", String.class, String.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if ("desktop_cell_count_in_db".equals(param.args[0])) param.setResult("5x7");
                }
            });
        } catch (Throwable ignored) {}
    }

    // 2. 强制保留 4 列时的原始图标物理尺寸（防止因 5 列格子变窄而等比缩小图标）
    private void hookIconOriginalSize(ClassLoader classLoader) {
        try {
            Class<?> prefsClass = XposedHelpers.findClass("com.miui.home.launcher.common.PreferenceUtils", classLoader);
            XposedHelpers.findAndHookMethod(prefsClass, "getFloat", String.class, float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if ("icon_size_scale".equals(param.args[0])) param.setResult(TARGET_ICON_SCALE);
                }
            });
            XposedHelpers.findAndHookMethod(prefsClass, "putFloat", String.class, float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    if ("icon_size_scale".equals(param.args[0])) param.args[1] = TARGET_ICON_SCALE;
                }
            });
        } catch (Throwable ignored) {}

        try {
            Class<?> deviceConfig = XposedHelpers.findClass("com.miui.home.launcher.DeviceConfig", classLoader);
            for (Method m : deviceConfig.getDeclaredMethods()) {
                String name = m.getName();
                if ((name.equals("getIconWidth") || name.equals("getIconHeight"))
                        && m.getReturnType() == int.class && m.getParameterCount() == 0) {
                    XposedBridge.hookMethod(m, new XC_MethodHook() {
                        @Override
                        protected void afterHookedMethod(MethodHookParam param) {
                            int orig = (int) param.getResult();
                            // 按 5/4 比例还原回 4 列时的物理像素宽度
                            if (orig > 0 && orig < 165) {
                                param.setResult((int) (orig * 1.18f));
                            }
                        }
                    });
                }
            }
        } catch (Throwable ignored) {}
    }

    // 3. 天气及宽幅小部件自适应（将原 4 列满宽 spanX=4 自动扩展为 5 列满宽 spanX=5）
    private void hookWidgetAutoSpan(ClassLoader classLoader) {
        try {
            Class<?> widgetInfoClass = XposedHelpers.findClass("com.miui.home.launcher.LauncherAppWidgetInfo", classLoader);
            XposedBridge.hookAllConstructors(widgetInfoClass, new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        Field spanXField = XposedHelpers.findField(widgetInfoClass, "spanX");
                        int spanX = spanXField.getInt(param.thisObject);
                        if (spanX == 4) {
                            spanXField.setInt(param.thisObject, 5);
                        }
                    } catch (Throwable ignored) {}
                }
            });
        } catch (Throwable ignored) {}
    }

    // 4. 彻底替换“添加小工具”点击跳转：不进入空白智能助理商城，直接弹出原生小部件列表
    private void hookNativeWidgetDialog(ClassLoader classLoader) {
        try {
            Class<?> launcherClass = XposedHelpers.findClass("com.miui.home.launcher.Launcher", classLoader);
            XposedHelpers.findAndHookMethod(launcherClass, "startActivity", Intent.class, Bundle.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Intent intent = (Intent) param.args[0];
                    if (intent == null) return;
                    ComponentName comp = intent.getComponent();
                    String dataStr = intent.getDataString();
                    boolean isWidgetPicker = (comp != null && comp.getClassName().contains("PickerHomeActivity"))
                            || (dataStr != null && dataStr.startsWith("widget://"));
                    if (isWidgetPicker) {
                        param.setResult(null);
                        Activity launcher = (Activity) param.thisObject;
                        launcher.runOnUiThread(() -> showNativeWidgetChooser(launcher));
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    // 原生全本地小部件选择器弹窗（直接读取系统 AppWidgetManager，零网络依赖、零白屏）
    private void showNativeWidgetChooser(final Activity activity) {
        try {
            AppWidgetManager awm = AppWidgetManager.getInstance(activity);
            final List<AppWidgetProviderInfo> providers = awm.getInstalledProviders();
            PackageManager pm = activity.getPackageManager();

            final List<String> labels = new ArrayList<>();
            final List<Drawable> icons = new ArrayList<>();
            for (AppWidgetProviderInfo info : providers) {
                String appName = "";
                try {appName = pm.getApplicationLabel(pm.getApplicationInfo(info.provider.getPackageName(), 0)).toString() + " - ";
} catch (Throwable ignored) {}
labels.add(appName + info.loadLabel(pm));
Drawable d = info.loadPreviewImage(activity, 0);
if (d == null) d = info.loadIcon(activity, 0);
icons.add(d);
}
ArrayAdapter adapter = new ArrayAdapter(activity, android.R.layout.simple_list_item_1, labels) {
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
// 调用系统原生绑定/添加流程将选中的小部件直接添加到桌面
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


   
