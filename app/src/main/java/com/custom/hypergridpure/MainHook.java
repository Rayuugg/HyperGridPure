package com.custom.hypergridpure;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import java.lang.reflect.Method;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;

public class MainHook implements IXposedHookLoadPackage {

    private static final float ORIGINAL_ICON_SCALE = 0.88f;

    @Override
    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if ("com.miui.home".equals(lpparam.packageName)) {
            XposedBridge.log("HyperGridPure: 已注入系统桌面");
            hookHyperOS3GridAndIcon(lpparam.classLoader);
            hookHyperOS3WidgetJump(lpparam.classLoader);
        } else if ("com.miui.personalassistant".equals(lpparam.packageName)) {
            XposedBridge.log("HyperGridPure: 已注入智能助理");
            hookHyperOS3PickerActivity(lpparam.classLoader);
        }
    }

    private void hookHyperOS3GridAndIcon(ClassLoader classLoader) {
        String[] targetClasses = {
            "com.miui.home.launcher.DeviceConfig",
            "com.miui.home.launcher.allapps.LauncherMode",
            "com.miui.home.launcher.common.GridConfig",
            "com.miui.home.launcher.util.Config"
        };

        for (String clsName : targetClasses) {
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
                    } else if ((name.contains("IconScale") || name.contains("IconSizeScale") || name.contains("CellIconScale"))
                            && m.getReturnType() == float.class && m.getParameterCount() == 0) {
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(ORIGINAL_ICON_SCALE));
                    }
                }
            } catch (Throwable ignored) {}
        }

        try {
            Class<?> prefsClass = XposedHelpers.findClass("com.miui.home.launcher.common.PreferenceUtils", classLoader);
            XposedHelpers.findAndHookMethod(prefsClass, "getInt", String.class, int.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if ("pref_key_cell_x".equals(key)) {
                        param.setResult(5);
                    } else if ("pref_key_cell_y".equals(key)) {
                        param.setResult(7);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(prefsClass, "getString", String.class, String.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if ("desktop_cell_count_in_db".equals(key)) {
                        param.setResult("5x7");
                    }
                }
            });

            XposedHelpers.findAndHookMethod(prefsClass, "getFloat", String.class, float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if ("icon_size_scale".equals(key)) {
                        param.setResult(ORIGINAL_ICON_SCALE);
                    }
                }
            });

            XposedHelpers.findAndHookMethod(prefsClass, "putFloat", String.class, float.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    String key = (String) param.args[0];
                    if ("icon_size_scale".equals(key)) {
                        param.args[1] = ORIGINAL_ICON_SCALE;
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private void hookHyperOS3WidgetJump(ClassLoader classLoader) {
        String[] gadgetClasses = {
            "com.miui.home.launcher.gadget.GadgetFactory",
            "com.miui.home.launcher.widget.WidgetManager",
            "com.miui.home.launcher.common.Utilities"
        };
        for (String clsName : gadgetClasses) {
            try {
                Class<?> clazz = XposedHelpers.findClass(clsName, classLoader);
                for (Method m : clazz.getDeclaredMethods()) {
                    String name = m.getName();
                    if ((name.contains("PaPicker") || name.contains("WidgetStore") || name.contains("SupportAssistantPicker"))
                            && m.getReturnType() == boolean.class) {
                        XposedBridge.hookMethod(m, XC_MethodReplacement.returnConstant(false));
                    }
                }
            } catch (Throwable ignored) {}
        }

        try {
            Class<?> launcherClass = XposedHelpers.findClass("com.miui.home.launcher.Launcher", classLoader);
            XposedHelpers.findAndHookMethod(launcherClass, "startActivity", Intent.class, Bundle.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Intent intent = (Intent) param.args[0];
                    if (intent == null) return;
                    ComponentName comp = intent.getComponent();
                    String dataStr = intent.getDataString();
                    boolean isPicker = (comp != null && comp.getClassName().contains("PickerHomeActivity"))
                            || (dataStr != null && dataStr.startsWith("widget://"));
                    if (isPicker) {
                        intent.putExtra("is_from_home_all_app", true);
                        intent.putExtra("page", "all");
                        intent.putExtra("show_all_app", true);
                        intent.putExtra("tab", "all_app");
                    }
                }
            });
        } catch (Throwable ignored) {}
    }

    private void hookHyperOS3PickerActivity(ClassLoader classLoader) {
        try {
            Class<?> pickerActivity = XposedHelpers.findClass(
                "com.miui.personalassistant.picker.business.home.pages.PickerHomeActivity", classLoader);
            XposedHelpers.findAndHookMethod(pickerActivity, "onCreate", Bundle.class, new XC_MethodHook() {
                @Override
                protected void beforeHookedMethod(MethodHookParam param) {
                    Activity activity = (Activity) param.thisObject;
                    Intent intent = activity.getIntent();
                    if (intent != null) {
                        intent.putExtra("is_from_home_all_app", true);
                        intent.putExtra("page", "all");
                        intent.putExtra("show_all_app", true);
                        intent.putExtra("tab", "all_app");
                        if (intent.getData() == null) {
                            intent.setData(Uri.parse("widget://picker/all"));
                        }
                    }
                }
            });
        } catch (Throwable ignored) {}
    }
}
