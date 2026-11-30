package com.tieyazida.claudemusic;

import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.util.TypedValue;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;

import com.google.android.material.bottomsheet.BottomSheetDialog;
import com.tieyazida.claudemusic.model.Song;
import com.tieyazida.claudemusic.player.LibraryStore;
import com.tieyazida.claudemusic.player.PlayerManager;
import com.tieyazida.claudemusic.util.MusicDownloader;
import com.tieyazida.claudemusic.util.TaskRunner;

/**
 * 歌曲「更多」菜单底部弹窗。
 */
public final class SongMenuSheet {
    private SongMenuSheet() {
    }

    public static void show(Context context, Song song) {
        show(context, song, null, null);
    }

    public static void show(Context context, Song song, String mode, String playlistName) {
        if (song == null) {
            return;
        }
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        View sheet = LayoutInflater.from(context).inflate(R.layout.sheet_song_menu, null);
        LinearLayout root = (LinearLayout) sheet;

        if ("playlist".equals(mode) && playlistName != null) {
            // 放在「更多」标题下方，而不是插到标题上面。
            root.addView(pickerRow(context, "从歌单移除", v -> {
                LibraryStore.get(context).removeSongFromPlaylist(playlistName, song);
                Toast.makeText(context, "已从歌单移除", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            }), 1);
        } else if ("download".equals(mode)) {
            root.addView(pickerRow(context, "删除下载", v -> {
                LibraryStore.get(context).removeDownload(song);
                Toast.makeText(context, "已删除下载", Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            }), 1);
            // 已下载页面不提供下载选项
            sheet.findViewById(R.id.menu_download).setVisibility(View.GONE);
        }

        sheet.findViewById(R.id.menu_play_next).setOnClickListener(v -> {
            PlayerManager.get().playNext(song);
            dialog.dismiss();
        });
        sheet.findViewById(R.id.menu_like).setOnClickListener(v -> {
            LibraryStore.get(context).toggleFavorite(song);
            Toast.makeText(context,
                    LibraryStore.get(context).isFavorite(song) ? "已喜欢" : "已取消喜欢",
                    Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
        sheet.findViewById(R.id.menu_add_playlist).setOnClickListener(v -> {
            dialog.dismiss();
            showPlaylistPicker(context, song);
        });
        sheet.findViewById(R.id.menu_download).setOnClickListener(v -> {
            dialog.dismiss();
            showQualitySheet(context, song);
        });
        sheet.findViewById(R.id.menu_comment).setOnClickListener(v -> {
            Toast.makeText(context, "评论功能开发中", Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        });
        sheet.findViewById(R.id.menu_share).setOnClickListener(v -> {
            share(context, song);
            dialog.dismiss();
        });

        dialog.setContentView(sheet);
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        }
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });
        dialog.show();
    }

    private static void showPlaylistPicker(Context context, Song song) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(context, 16), dp(context, 20), dp(context, 16), dp(context, 16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);

        TextView title = new TextView(context);
        title.setText("收藏到歌单");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);

        container.addView(pickerRow(context, "我喜欢的音乐", v -> {
            LibraryStore.get(context).toggleFavorite(song);
            Toast.makeText(context,
                    LibraryStore.get(context).isFavorite(song) ? "已喜欢" : "已取消喜欢",
                    Toast.LENGTH_SHORT).show();
            dialog.dismiss();
        }));

        for (String name : LibraryStore.get(context).getPlaylists()) {
            container.addView(pickerRow(context, name, v -> {
                LibraryStore.get(context).addSongToPlaylist(name, song);
                Toast.makeText(context, "已收藏到 " + name, Toast.LENGTH_SHORT).show();
                dialog.dismiss();
            }));
        }

        container.addView(pickerRow(context, "新建歌单", v -> {
            dialog.dismiss();
            showCreateDialog(context, song);
        }));

        dialog.setContentView(container);
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        }
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });
        dialog.show();
    }

    private static TextView pickerRow(Context context, String text, View.OnClickListener listener) {
        TextView row = new TextView(context);
        row.setText(text);
        row.setTextColor(Color.WHITE);
        row.setTextSize(15);
        row.setPadding(0, dp(context, 14), 0, dp(context, 14));
        TypedValue tv = new TypedValue();
        context.getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        row.setBackgroundResource(tv.resourceId);
        row.setOnClickListener(listener);
        return row;
    }

    private static void showCreateDialog(Context context, Song song) {
        EditText input = new EditText(context);
        input.setHint("歌单名称");
        new AlertDialog.Builder(context)
                .setTitle("新建歌单")
                .setView(input)
                .setPositiveButton("创建", (d, w) -> {
                    String name = input.getText().toString().trim();
                    if (!name.isEmpty()) {
                        LibraryStore.get(context).createPlaylist(name);
                        LibraryStore.get(context).addSongToPlaylist(name, song);
                        Toast.makeText(context, "已收藏到 " + name, Toast.LENGTH_SHORT).show();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void showQualitySheet(Context context, Song song) {
        BottomSheetDialog dialog = new BottomSheetDialog(context);
        LinearLayout container = new LinearLayout(context);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(context, 16), dp(context, 20), dp(context, 16), dp(context, 16));
        container.setBackgroundResource(R.drawable.bg_sheet_top);

        TextView title = new TextView(context);
        title.setText("下载音质");
        title.setTextColor(Color.WHITE);
        title.setTextSize(18);
        title.setTypeface(null, Typeface.BOLD);
        container.addView(title);

        for (String q : new String[]{"128k", "192k", "320k", "flac"}) {
            container.addView(pickerRow(context, qualityName(q), v -> {
                download(context, song, q);
                dialog.dismiss();
            }));
        }

        dialog.setContentView(container);
        if (dialog.getWindow() != null) {
            dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        }
        dialog.setOnShowListener(d -> {
            FrameLayout bottomSheet = dialog.findViewById(com.google.android.material.R.id.design_bottom_sheet);
            if (bottomSheet != null) {
                bottomSheet.setBackgroundColor(Color.TRANSPARENT);
            }
        });
        dialog.show();
    }

    private static String qualityName(String q) {
        switch (q == null ? "" : q) {
            case "128k":
                return "标准";
            case "192k":
                return "较高";
            case "320k":
                return "极高";
            case "flac":
                return "无损";
            default:
                return "极高";
        }
    }

    private static void download(Context context, Song song, String q) {
        final String quality = q == null ? PlayerManager.get().getQuality() : q;
        TaskRunner.run(() -> {
            MusicDownloader.Result result = MusicDownloader.download(context, song, quality);
            if (result.ok) {
                LibraryStore.get(context).addDownload(song);
            }
            TaskRunner.runOnMain(() -> Toast.makeText(context,
                    result.ok ? "已下载到 音乐/ClaudeMusic" : result.message,
                    Toast.LENGTH_SHORT).show());
        });
    }

    private static void share(Context context, Song song) {
        try {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, song.name + " - " + song.singer);
            context.startActivity(Intent.createChooser(i, context.getString(R.string.share)));
        } catch (Exception ignored) {
        }
    }

    private static int dp(Context context, int value) {
        return (int) (context.getResources().getDisplayMetrics().density * value);
    }
}
