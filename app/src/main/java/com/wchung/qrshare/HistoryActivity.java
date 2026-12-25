package com.wchung.qrshare;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import java.text.DateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class HistoryActivity extends AppCompatActivity {

    public static final String EXTRA_SELECTED = "selected_text";

    private LinearLayout list;
    private View emptyGroup;
    private boolean animateEntrance = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        UiMotion.configureCloseTransition(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_history);

        boolean night = (getResources().getConfiguration().uiMode
                & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        WindowInsetsControllerCompat controller =
                WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());
        if (controller != null) {
            controller.setAppearanceLightStatusBars(!night);
            controller.setAppearanceLightNavigationBars(!night);
        }

        Toolbar toolbar = findViewById(R.id.toolbar);
        setSupportActionBar(toolbar);
        if (getSupportActionBar() != null) {
            getSupportActionBar().setDisplayHomeAsUpEnabled(true);
        }

        View scroll = findViewById(R.id.history_scroll);
        applyInsets(toolbar, scroll);

        list = findViewById(R.id.history_list);
        emptyGroup = findViewById(R.id.history_empty_group);
        toolbar.setNavigationOnClickListener(v -> finish());

        animateEntrance = savedInstanceState == null;
        render();
    }

    @Override
    public void finish() {
        super.finish();
        UiMotion.applyFinishTransition(this);
    }

    private void applyInsets(Toolbar toolbar, View scroll) {
        ViewCompat.setOnApplyWindowInsetsListener(toolbar, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(insets.left, insets.top, insets.right, 0);
            return windowInsets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(scroll, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(insets.left, 0, insets.right, insets.bottom);
            return windowInsets;
        });
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_history, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        if (item.getItemId() == R.id.action_clear) {
            confirmClear();
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void confirmClear() {
        if (HistoryStore.load(this).isEmpty()) {
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.history_clear)
                .setMessage(R.string.history_clear_confirm)
                .setPositiveButton(R.string.history_clear, (dialog, which) -> {
                    HistoryStore.clear(this);
                    QrWidget.refresh(this);
                    render();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void render() {
        list.removeAllViews();
        List<HistoryStore.Entry> entries = HistoryStore.load(this);
        if (entries.isEmpty()) {
            UiMotion.showPill(emptyGroup);
            animateEntrance = false;
            return;
        }
        emptyGroup.setVisibility(View.GONE);

        LayoutInflater inflater = LayoutInflater.from(this);
        DateFormat format = DateFormat.getDateTimeInstance(
                DateFormat.MEDIUM, DateFormat.SHORT, Locale.getDefault());

        boolean stagger = animateEntrance;
        animateEntrance = false;
        int index = 0;
        for (HistoryStore.Entry entry : entries) {
            View row = inflater.inflate(R.layout.item_history, list, false);
            TextView text = row.findViewById(R.id.item_text);
            TextView kindView = row.findViewById(R.id.item_kind);
            TextView meta = row.findViewById(R.id.item_meta);

            text.setText(entry.text);
            kindView.setText(kindLabel(entry.kind));
            meta.setText(format.format(new Date(entry.time)));

            row.setOnClickListener(v -> openEntry(entry.text));
            row.setOnLongClickListener(v -> {
                showEntryMenu(v, entry);
                return true;
            });
            list.addView(row);
            if (stagger && index < 10) {
                UiMotion.fadeInUp(row, index * 26L, 12f);
            }
            index++;
        }
    }

    private String kindLabel(String kind) {
        if (kind == null) {
            return getString(R.string.kind_text);
        }
        switch (kind) {
            case "wifi":
                return getString(R.string.kind_wifi);
            case "contact":
                return getString(R.string.kind_contact);
            case "event":
                return getString(R.string.kind_event);
            case "upi":
                return getString(R.string.kind_upi);
            case "2fa":
                return getString(R.string.kind_2fa);
            case "location":
                return getString(R.string.kind_location);
            case "email":
                return getString(R.string.kind_email);
            case "sms":
                return getString(R.string.kind_sms);
            case "phone":
                return getString(R.string.kind_phone);
            case "file":
                return getString(R.string.kind_file);
            case "link":
                return getString(R.string.kind_link);
            default:
                return getString(R.string.kind_text);
        }
    }

    private void openEntry(String text) {
        Intent data = new Intent();
        data.putExtra(EXTRA_SELECTED, text);
        setResult(RESULT_OK, data);
        finish();
    }

    private void showEntryMenu(View anchor, HistoryStore.Entry entry) {
        PopupMenu menu = new PopupMenu(this, anchor);
        menu.getMenu().add(0, 1, 0, R.string.history_show_qr);
        menu.getMenu().add(0, 2, 1, R.string.history_copy);
        String action = IntentUtil.isFilePayload(entry.text)
                ? null : PayloadActions.label(this, entry.text);
        if (action != null) {
            menu.getMenu().add(0, 3, 2, action);
        }
        menu.getMenu().add(0, 4, 3, R.string.delete);
        menu.setOnMenuItemClickListener(item -> {
            switch (item.getItemId()) {
                case 1:
                    openEntry(entry.text);
                    return true;
                case 2:
                    copy(entry.text);
                    return true;
                case 3:
                    PayloadActions.perform(this, entry.text);
                    return true;
                case 4:
                    confirmDelete(entry);
                    return true;
                default:
                    return false;
            }
        });
        menu.show();
    }

    private void copy(String text) {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(
                    ClipData.newPlainText(getString(R.string.app_name), text));
            Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show();
        }
    }

    private void confirmDelete(HistoryStore.Entry entry) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.history_delete)
                .setMessage(entry.text.length() > 120
                        ? entry.text.substring(0, 120) + "…" : entry.text)
                .setPositiveButton(R.string.delete, (dialog, which) -> {
                    HistoryStore.remove(this, entry.text, entry.time);
                    QrWidget.refresh(this);
                    render();
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }
}
