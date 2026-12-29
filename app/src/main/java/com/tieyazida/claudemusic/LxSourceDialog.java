package com.tieyazida.claudemusic;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tieyazida.claudemusic.api.LxSourceManager;
import com.tieyazida.claudemusic.api.LxSourcePool;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * 自定义音源管理：导入 / 启用 / 删除 LX Music 用户音源脚本（userApi 格式）。
 */
public final class LxSourceDialog {
    private static final int REQUEST_PICK_FILE = 4101;

    private LxSourceDialog() {
    }

    public static void show(Activity activity) {
        if (activity == null) return;
        LxSourceManager manager = LxSourceManager.get(activity);
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0);

        TextView intro = text(activity, "导入 LX Music 的自定义音源脚本（userApi 格式 JS 文件或脚本源码），启用后播放将优先使用自定义音源取链。", 12, 0xFF888888);
        box.addView(intro);

        final LinearLayout listBox = new LinearLayout(activity);
        listBox.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(listBox);
        box.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 320)));

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("自定义音源")
                .setView(box)
                .setPositiveButton("导入脚本", null)
                .setNeutralButton("从文件导入", null)
                .setNegativeButton("关闭", null)
                .create();

        final Runnable[] refresh = new Runnable[1];
        refresh[0] = () -> {
            listBox.removeAllViews();
            List<JSONObject> scripts = manager.getScripts();
            if (scripts.isEmpty()) {
                TextView empty = text(activity, "还没有自定义音源脚本。", 13, 0xFF888888);
                empty.setPadding(0, dp(activity, 16), 0, 0);
                listBox.addView(empty);
                return;
            }
            for (JSONObject meta : scripts) {
                final String id = meta.optString("id");
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0, dp(activity, 10), 0, dp(activity, 10));

                LinearLayout head = new LinearLayout(activity);
                head.setGravity(Gravity.CENTER_VERTICAL);
                head.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout texts = new LinearLayout(activity);
                texts.setOrientation(LinearLayout.VERTICAL);
                texts.addView(text(activity, meta.optString("name", "自定义音源"), 15, 0xFF1E1E1E));
                String sub = "";
                if (!meta.optString("version").isEmpty()) sub += "v" + meta.optString("version") + " ";
                if (!meta.optString("author").isEmpty()) sub += "· " + meta.optString("author");
                if ("pool".equals(meta.optString("source"))) sub += (sub.isEmpty() ? "" : " ") + "· 音源池";
                if (!sub.isEmpty()) texts.addView(text(activity, sub, 11, 0xFF888888));
                head.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

                Switch sw = new Switch(activity);
                sw.setChecked(meta.optBoolean("enabled", true));
                sw.setOnCheckedChangeListener((b, checked) -> manager.setScriptEnabled(id, checked));
                head.addView(sw);

                TextView del = text(activity, "删除", 13, 0xFFE53935);
                del.setPadding(dp(activity, 12), dp(activity, 6), 0, dp(activity, 6));
                del.setOnClickListener(v -> new AlertDialog.Builder(activity)
                        .setMessage("删除「" + meta.optString("name", "自定义音源") + "」？")
                        .setPositiveButton("删除", (d, w) -> {
                            manager.removeScript(id);
                            refresh[0].run();
                        })
                        .setNegativeButton("取消", null)
                        .show());
                head.addView(del);
                row.addView(head);
                listBox.addView(row);
                View sep = new View(activity);
                sep.setBackgroundColor(0xFFE0E0E0);
                listBox.addView(sep, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(activity, 1)));
            }
        };
        refresh[0].run();

        dialog.setOnShowListener(d -> {
            Button importBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            if (importBtn != null) {
                importBtn.setTextColor(0xFFEC4141);
                importBtn.setOnClickListener(v -> showPasteDialog(activity, manager, refresh[0]));
            }
            Button fileBtn = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
            if (fileBtn != null) {
                fileBtn.setText("音源池");
                fileBtn.setTextColor(0xFFEC4141);
                fileBtn.setOnLongClickListener(v -> {
                    pickFile(activity);
                    return true;
                });
                fileBtn.setOnClickListener(v -> {
                    fileBtn.setEnabled(false);
                    fileBtn.setText("正在导入…");
                    LxSourcePool.importBuiltIn(activity, new LxSourcePool.Callback() {
                        @Override
                        public void onProgress(int done, int total, String name) {
                            activity.runOnUiThread(() -> {
                                if (fileBtn.isEnabled()) return;
                                fileBtn.setText("导入中 " + Math.min(done, total) + "/" + total);
                            });
                        }

                        @Override
                        public void onDone(int ok, int fail, java.util.List<String> errors) {
                            activity.runOnUiThread(() -> {
                                fileBtn.setEnabled(true);
                                fileBtn.setText("音源池");
                                String msg = ok > 0
                                        ? "已自动安装 " + ok + " 个音源" + (fail > 0 ? "，失败 " + fail + " 个（可在自定义音源里逐个重试）" : "")
                                        : "音源池导入失败，请检查网络或稍后重试";
                                Toast.makeText(activity, msg, Toast.LENGTH_LONG).show();
                                refresh[0].run();
                            });
                        }
                    });
                });
            }
        });
        dialog.show();
    }

    private static void showPasteDialog(Activity activity, LxSourceManager manager, Runnable refresh) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(activity, 20), dp(activity, 8), dp(activity, 20), 0);
        EditText nameInput = new EditText(activity);
        nameInput.setHint("音源名称（可留空，自动读取脚本 @name）");
        nameInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        box.addView(nameInput);
        EditText scriptInput = new EditText(activity);
        scriptInput.setHint("粘贴脚本源码，或自动读取剪贴板");
        scriptInput.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        scriptInput.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        scriptInput.setMinLines(8);
        scriptInput.setMaxLines(12);
        box.addView(scriptInput);

        ClipboardManager cm = (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (cm != null && cm.hasPrimaryClip()) {
            ClipData clip = cm.getPrimaryClip();
            if (clip != null && clip.getItemCount() > 0) {
                CharSequence cs = clip.getItemAt(0).coerceToText(activity);
                if (cs != null && cs.length() > 20) {
                    scriptInput.setText(cs.toString());
                }
            }
        }

        new AlertDialog.Builder(activity)
                .setTitle("导入自定义音源")
                .setView(box)
                .setPositiveButton("保存", (d, w) -> {
                    String script = scriptInput.getText() == null ? "" : scriptInput.getText().toString();
                    String id = manager.addScript(nameInput.getText() == null ? "" : nameInput.getText().toString(), script);
                    if (id == null) {
                        Toast.makeText(activity, "脚本为空或格式无效", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(activity, "已导入自定义音源", Toast.LENGTH_SHORT).show();
                        refresh.run();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void pickFile(Activity activity) {
        try {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            intent.addCategory(Intent.CATEGORY_OPENABLE);
            intent.setType("*/*");
            activity.startActivityForResult(intent, REQUEST_PICK_FILE);
        } catch (Exception e) {
            Toast.makeText(activity, "无法打开文件选择器", Toast.LENGTH_SHORT).show();
        }
    }

    /** 由 Activity 的 onActivityResult 转发，读取所选 JS 文件并导入。 */
    public static boolean onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_PICK_FILE || resultCode != Activity.RESULT_OK || data == null) return false;
        Uri uri = data.getData();
        if (uri == null) return true;
        try {
            InputStream is = activity.getContentResolver().openInputStream(uri);
            if (is == null) return true;
            StringBuilder sb = new StringBuilder();
            BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
            String line;
            while ((line = reader.readLine()) != null) sb.append(line).append('\n');
            reader.close();
            String id = LxSourceManager.get(activity).addScript("", sb.toString());
            Toast.makeText(activity, id != null ? "已导入自定义音源" : "脚本为空或格式无效", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(activity, "读取文件失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
        }
        return true;
    }

    private static TextView text(Context ctx, String s, int sizeSp, int color) {
        TextView tv = new TextView(ctx);
        tv.setText(s);
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        tv.setTextColor(color);
        return tv;
    }

    private static int dp(Context ctx, int v) {
        return Math.round(ctx.getResources().getDisplayMetrics().density * v);
    }
}
