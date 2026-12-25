package com.wchung.qrshare;

import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.InputMethodManager;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.appcompat.widget.Toolbar;
import androidx.core.content.ContextCompat;
import androidx.core.content.FileProvider;
import androidx.core.graphics.Insets;
import androidx.core.graphics.drawable.DrawableCompat;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.google.zxing.NotFoundException;
import com.google.zxing.WriterException;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicInteger;

public class MainActivity extends AppCompatActivity {

    private static final String STATE_PAGES = "state_pages";
    private static final String STATE_PAGE_INDEX = "state_page_index";
    private static final String STATE_LAST_RECORDED = "state_last_recorded";
    private static final int MAX_STATE_CHARS = 200_000;

    private static final long RENDER_DELAY_MS = 180L;
    private static final long CACHE_MAX_AGE_MS = 60L * 60L * 1000L;

    private static final int[] SWATCH_COLORS = {
            0xFF000000, 0xFF374151, 0xFFB91C1C, 0xFFB45309,
            0xFF047857, 0xFF0F766E, 0xFF1D4ED8, 0xFF6D28D9,
            0xFF9D174D, 0xFF111827, 0xFFFFFFFF, 0xFFF3F4F6
    };
    private static final int[] BACKGROUND_COLORS = {
            0xFFFFFFFF, 0xFFFFFBF0, 0xFF000000, 0xFF111827
    };

    private EditText input;
    private ImageView qrView;
    private View placeholderGroup;
    private TextView budgetView;
    private TextView placeholder;
    private View clipboardButton;
    private View pagerBar;
    private TextView pageView;
    private View actionStrip;
    private TextView btnQuickUse;
    private View clearButton;

    private final List<String> pages = new ArrayList<>();
    private int pageIndex;
    private int eccIndex = QrCapacity.DEFAULT_ECC;
    private Bitmap currentBitmap;
    private String lastRecorded;
    private String lastRenderedKey;
    private boolean pendingClipboardPaste;
    private byte[] pendingDocBytes;
    private boolean pendingDocRecordHistory;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable renderTask = this::render;
    private final ExecutorService workExecutor = Executors.newSingleThreadExecutor();
    private final AtomicInteger renderGeneration = new AtomicInteger();

    private ActivityResultLauncher<Intent> scanLauncher;
    private ActivityResultLauncher<Intent> historyLauncher;
    private ActivityResultLauncher<String> logoLauncher;
    private ActivityResultLauncher<Intent> createDocLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_main);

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

        View root = findViewById(R.id.main);
        applyInsets(toolbar, root);

        input = findViewById(R.id.qr_subtitle);
        qrView = findViewById(R.id.image_view_qr);
        placeholderGroup = findViewById(R.id.placeholder_group);
        budgetView = findViewById(R.id.tv_budget);
        placeholder = findViewById(R.id.tv_placeholder);
        clipboardButton = findViewById(R.id.btn_clipboard);
        pagerBar = findViewById(R.id.pager_bar);
        pageView = findViewById(R.id.tv_page);
        actionStrip = findViewById(R.id.action_strip);
        btnQuickUse = findViewById(R.id.btn_quick_use);
        clearButton = findViewById(R.id.btn_clear);

        View btnQuickShare = findViewById(R.id.btn_quick_share);
        View btnQuickSave = findViewById(R.id.btn_quick_save);
        View btnQuickCopy = findViewById(R.id.btn_quick_copy);

        eccIndex = QrStyle.ecc(this);

        scanLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        String text = result.getData().getStringExtra(ScanActivity.EXTRA_RESULT);
                        if (text != null) {
                            setSingleText(text);
                        }
                    }
                });

        historyLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                        String text = result.getData().getStringExtra(HistoryActivity.EXTRA_SELECTED);
                        if (text != null) {
                            setSingleText(text);
                        }
                    }
                });

        logoLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri == null) {
                        return;
                    }
                    final Context appContext = getApplicationContext();
                    runWork(() -> {
                        try {
                            QrStyle.setLogo(appContext, uri);
                            QrWidget.refresh(appContext);
                            handler.post(() -> {
                                if (!isFinishing() && !isDestroyed()) {
                                    render();
                                }
                            });
                        } catch (IOException e) {
                            handler.post(() -> {
                                if (!isFinishing() && !isDestroyed()) {
                                    toast(getString(R.string.logo_failed));
                                }
                            });
                        }
                    });
                });

        createDocLauncher = registerForActivityResult(
                new ActivityResultContracts.StartActivityForResult(),
                result -> {
                    byte[] bytes = pendingDocBytes;
                    boolean record = pendingDocRecordHistory;
                    pendingDocBytes = null;
                    pendingDocRecordHistory = false;
                    if (result.getResultCode() == RESULT_OK && result.getData() != null
                            && result.getData().getData() != null && bytes != null) {
                        writeDocument(result.getData().getData(), bytes, record);
                    }
                });

        Button prev = findViewById(R.id.btn_prev);
        Button next = findViewById(R.id.btn_next);
        prev.setOnClickListener(v -> showPage(pageIndex - 1));
        next.setOnClickListener(v -> showPage(pageIndex + 1));
        clipboardButton.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            pasteFromClipboard();
        });
        clearButton.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            setSingleText("");
        });

        btnQuickShare.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            shareImage();
        });
        btnQuickSave.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            saveImage();
        });
        btnQuickCopy.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            copyText();
        });
        btnQuickUse.setOnClickListener(v -> {
            UiMotion.tapPulse(v);
            performPrimaryAction(input.getText().toString());
        });

        qrView.setOnClickListener(UiMotion::tapPulse);
        qrView.setOnLongClickListener(this::showImageMenu);

        input.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                if (!pages.isEmpty() && pageIndex >= 0 && pageIndex < pages.size()) {
                    pages.set(pageIndex, s.toString());
                }
                updateClearButton(s);
                handler.removeCallbacks(renderTask);
                handler.postDelayed(renderTask, RENDER_DELAY_MS);
            }
        });

        runWork(this::cleanupCache);

        if (savedInstanceState != null) {
            restoreState(savedInstanceState);
        } else {
            UiMotion.fadeInUp(findViewById(R.id.image_frame), 0L, 12f);
            UiMotion.fadeInUp(findViewById(R.id.frame_layout), 50L, 12f);
            handleIntent(getIntent());
        }
    }

    private void applyInsets(Toolbar toolbar, View root) {
        ViewCompat.setOnApplyWindowInsetsListener(toolbar, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout());
            v.setPadding(0, insets.top, 0, 0);
            return windowInsets;
        });
        ViewCompat.setOnApplyWindowInsetsListener(root, (v, windowInsets) -> {
            Insets insets = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars()
                            | WindowInsetsCompat.Type.displayCutout()
                            | WindowInsetsCompat.Type.ime());
            v.setPadding(insets.left, 0, insets.right, insets.bottom);
            return windowInsets;
        });
    }

    @Override
    protected void onSaveInstanceState(@NonNull Bundle outState) {
        super.onSaveInstanceState(outState);
        if (!pages.isEmpty() && pageIndex >= 0 && pageIndex < pages.size()) {
            pages.set(pageIndex, input.getText().toString());
        }
        int totalChars = 0;
        for (String p : pages) {
            totalChars += p.length();
        }
        if (totalChars <= MAX_STATE_CHARS) {
            outState.putStringArrayList(STATE_PAGES, new ArrayList<>(pages));
            outState.putInt(STATE_PAGE_INDEX, pageIndex);
        }
        if (lastRecorded != null && lastRecorded.length() <= MAX_STATE_CHARS / 2) {
            outState.putString(STATE_LAST_RECORDED, lastRecorded);
        }
    }

    private void restoreState(Bundle savedInstanceState) {
        ArrayList<String> savedPages = savedInstanceState.getStringArrayList(STATE_PAGES);
        pages.clear();
        if (savedPages != null && !savedPages.isEmpty()) {
            pages.addAll(savedPages);
            pageIndex = Math.max(0, Math.min(pages.size() - 1,
                    savedInstanceState.getInt(STATE_PAGE_INDEX, 0)));
            lastRecorded = savedInstanceState.getString(STATE_LAST_RECORDED);
            applyPage();
        } else {
            pages.add("");
            pageIndex = 0;
            lastRecorded = savedInstanceState.getString(STATE_LAST_RECORDED);
            updatePager();
        }
    }

    @Override
    protected void onRestoreInstanceState(@NonNull Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        String restored = input.getText().toString();
        if (pages.size() == 1 && !restored.equals(pages.get(0))) {
            pages.set(0, restored);
        }
        render();
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (!hasFocus) {
            return;
        }
        // On Android 10+, clipboard contents are only readable once the window has focus.
        if (pendingClipboardPaste) {
            pendingClipboardPaste = false;
            pasteFromClipboard();
        } else {
            updateClipboardOffer(input.getText().toString());
        }
    }

    @Override
    protected void onNewIntent(@NonNull Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleIntent(intent);
    }

    @Override
    protected void onPause() {
        super.onPause();
        recordHistory();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(renderTask);
        renderGeneration.incrementAndGet();
        workExecutor.shutdown();
        super.onDestroy();
    }

    // ---------------------------------------------------------------- intents

    private void handleIntent(Intent intent) {
        if (intent == null) {
            return;
        }
        if (intent.getBooleanExtra("from_clipboard", false)) {
            if (hasWindowFocus()) {
                pasteFromClipboard();
            } else {
                pendingClipboardPaste = true;
                if (pages.isEmpty()) {
                    pages.add("");
                    pageIndex = 0;
                    updatePager();
                    render();
                }
            }
            return;
        }
        String action = intent.getAction();
        boolean sharing = Intent.ACTION_SEND.equals(action)
                || Intent.ACTION_SEND_MULTIPLE.equals(action);
        if (!sharing) {
            if (pages.isEmpty()) {
                pages.add("");
                pageIndex = 0;
                updatePager();
                render();
            }
            return;
        }

        // A shared picture is almost always a screenshot of a code: read it,
        // and never fall through to Base64-packing the photo into the EditText.
        if (Intent.ACTION_SEND.equals(action) && intent.getType() != null
                && intent.getType().startsWith("image/")) {
            Uri uri = IntentUtil.streamOf(intent);
            if (pages.isEmpty()) {
                pages.add("");
                pageIndex = 0;
                updatePager();
                render();
            }
            if (uri != null) {
                decodeSharedImage(uri);
            } else {
                toast(getString(R.string.unreadable_data));
            }
            return;
        }

        final Context appContext = getApplicationContext();
        final Intent sharedIntent = new Intent(intent);
        runWork(() -> {
            try {
                List<IntentUtil.Item> items = IntentUtil.readShared(appContext, sharedIntent);
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    pages.clear();
                    for (IntentUtil.Item item : items) {
                        pages.add(item.text);
                    }
                    if (pages.isEmpty()) {
                        pages.add("");
                        toast(getString(R.string.unreadable_data));
                    } else if (pages.size() > 1) {
                        toast(getString(R.string.multiple_items_fmt, pages.size()));
                    }
                    pageIndex = 0;
                    applyPage();
                });
            } catch (IOException | SecurityException e) {
                handler.post(() -> {
                    if (isFinishing() || isDestroyed()) {
                        return;
                    }
                    pages.clear();
                    pages.add("");
                    pageIndex = 0;
                    applyPage();
                    toast(getString(R.string.unreadable_data));
                });
            }
        });
    }

    private void decodeSharedImage(Uri uri) {
        final Context appContext = getApplicationContext();
        runWork(() -> {
            try {
                String decoded = QrEngine.decodeUri(appContext, uri);
                handler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        setSingleText(decoded);
                    }
                });
            } catch (NotFoundException e) {
                handler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        toast(getString(R.string.scan_no_code));
                    }
                });
            } catch (IOException | SecurityException e) {
                handler.post(() -> {
                    if (!isFinishing() && !isDestroyed()) {
                        toast(getString(R.string.unreadable_data));
                    }
                });
            }
        });
    }

    private void setSingleText(String text) {
        pages.clear();
        pages.add(text == null ? "" : text);
        pageIndex = 0;
        applyPage();
    }

    private void applyPage() {
        updatePager();
        String text = pages.isEmpty() ? "" : pages.get(pageIndex);
        if (!text.contentEquals(input.getText())) {
            input.setText(text);
        }
        handler.removeCallbacks(renderTask);
        render();
    }

    private void updatePager() {
        if (pages.size() > 1) {
            pageView.setText(getString(R.string.page_fmt, pageIndex + 1, pages.size()));
            UiMotion.showPill(pagerBar);
        } else {
            UiMotion.hidePill(pagerBar);
        }
    }

    private void showPage(int index) {
        if (pages.size() <= 1) {
            return;
        }
        int target = Math.max(0, Math.min(pages.size() - 1, index));
        if (target == pageIndex) {
            return;
        }
        pages.set(pageIndex, input.getText().toString());
        pageIndex = target;
        applyPage();
    }

    private void pasteFromClipboard() {
        String text = readClipboard();
        if (text == null) {
            return;
        }
        setSingleText(text);
    }

    private boolean hasClipboardText() {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return false;
        }
        ClipDescription description = clipboard.getPrimaryClipDescription();
        if (description == null) {
            return false;
        }
        return description.hasMimeType(ClipDescription.MIMETYPE_TEXT_PLAIN)
                || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_HTML)
                || description.hasMimeType(ClipDescription.MIMETYPE_TEXT_URILIST);
    }

    private String readClipboard() {
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard == null || !clipboard.hasPrimaryClip()) {
            return null;
        }
        ClipData clip = clipboard.getPrimaryClip();
        if (clip == null || clip.getItemCount() == 0) {
            return null;
        }
        CharSequence text = clip.getItemAt(0).coerceToText(this);
        return text == null || text.length() == 0 ? null : text.toString();
    }

    // --------------------------------------------------------------- rendering

    private void render() {
        String text = input.getText().toString();
        updateClearButton(text);
        updateClipboardOffer(text);

        if (text.trim().isEmpty()) {
            renderGeneration.incrementAndGet();
            currentBitmap = null;
            lastRenderedKey = null;
            qrView.setImageDrawable(null);
            showPlaceholder(R.string.qr_placeholder);
            UiMotion.hidePill(budgetView);
            UiMotion.hidePill(actionStrip);
            return;
        }

        int length = QrCapacity.utf8Length(text);
        int baseEcc = QrCapacity.pickEcc(eccIndex, length);
        if (baseEcc < 0) {
            renderGeneration.incrementAndGet();
            currentBitmap = null;
            lastRenderedKey = null;
            qrView.setImageDrawable(null);
            showPlaceholder(R.string.qr_placeholder_too_large);
            budgetView.setTextColor(ContextCompat.getColor(this, R.color.budget_over));
            budgetView.setText(getString(R.string.data_too_large_fmt,
                    IntentUtil.formatSize(length),
                    IntentUtil.formatSize(QrCapacity.maxBytes(QrCapacity.ECC_L))));
            UiMotion.showPill(budgetView);
            UiMotion.hidePill(actionStrip);
            return;
        }

        final int generation = renderGeneration.incrementAndGet();
        final int requestedEcc = eccIndex;
        final int foreground = QrStyle.foreground(this);
        final int background = QrStyle.background(this);
        final boolean hasLogoFile = QrStyle.hasLogo(this);
        final Context appContext = getApplicationContext();

        runWork(() -> {
            Bitmap logo = hasLogoFile ? QrStyle.logo(appContext) : null;
            boolean useLogo = logo != null && QrCapacity.fitsWithLogo(length);
            int ecc = QrCapacity.effectiveEcc(requestedEcc, length, useLogo);
            String renderKey = text + "|" + ecc + "|" + foreground + "|" + background
                    + "|" + useLogo + "|" + System.identityHashCode(logo);
            try {
                Bitmap bitmap = QrEngine.encode(text, ecc, foreground, background,
                        useLogo ? logo : null);
                handler.post(() -> {
                    if (generation != renderGeneration.get() || isFinishing() || isDestroyed()) {
                        bitmap.recycle();
                        return;
                    }
                    currentBitmap = bitmap;
                    boolean changed = !renderKey.equals(lastRenderedKey);
                    lastRenderedKey = renderKey;
                    placeholderGroup.setVisibility(View.GONE);
                    qrView.setImageBitmap(currentBitmap);
                    if (changed || qrView.getVisibility() != View.VISIBLE) {
                        UiMotion.popIn(qrView);
                    }
                    boolean tight = QrCapacity.isTight(length, ecc);
                    budgetView.setTextColor(ContextCompat.getColor(this,
                            tight ? R.color.budget_warn : R.color.budget_ok));
                    budgetView.setText(getString(R.string.budget_fmt,
                            IntentUtil.formatSize(length),
                            IntentUtil.formatSize(QrCapacity.maxBytes(ecc)),
                            getString(R.string.ecc_short, QrCapacity.name(ecc))));
                    UiMotion.showPill(budgetView);
                    updateActionStrip(text);
                });
            } catch (WriterException e) {
                handler.post(() -> {
                    if (generation != renderGeneration.get() || isFinishing() || isDestroyed()) {
                        return;
                    }
                    currentBitmap = null;
                    lastRenderedKey = null;
                    qrView.setImageDrawable(null);
                    showPlaceholder(R.string.qr_placeholder_too_large);
                    UiMotion.hidePill(budgetView);
                    UiMotion.hidePill(actionStrip);
                    toast(getString(R.string.data_too_large));
                });
            }
        });
    }

    private void showPlaceholder(int textRes) {
        placeholder.setText(textRes);
        qrView.setVisibility(View.GONE);
        UiMotion.showPill(placeholderGroup);
    }

    private void updateClearButton(CharSequence text) {
        if (text != null && text.length() > 0) {
            UiMotion.showPill(clearButton);
        } else {
            UiMotion.hidePill(clearButton);
        }
    }

    private void updateActionStrip(String text) {
        String label = PayloadActions.label(this, text);
        if (label != null) {
            btnQuickUse.setText(label);
            UiMotion.showPill(btnQuickUse);
        } else {
            UiMotion.hidePill(btnQuickUse);
        }
        UiMotion.showPill(actionStrip);
    }

    private void updateClipboardOffer(String text) {
        boolean show = text.trim().isEmpty() && hasClipboardText();
        if (show) {
            UiMotion.showPill(clipboardButton);
        } else {
            UiMotion.hidePill(clipboardButton);
        }
    }

    private void performPrimaryAction(String text) {
        if (IntentUtil.isFilePayload(text)) {
            savePackedFile(text);
        } else {
            PayloadActions.perform(this, text);
        }
    }

    private void recordHistory() {
        String text = input.getText().toString();
        if (text.trim().isEmpty() || text.equals(lastRecorded)) {
            return;
        }
        lastRecorded = text;
        HistoryStore.add(this, text, Payloads.schemeOf(text));
        QrWidget.refresh(this);
    }

    // ------------------------------------------------------------------- menu

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);
        int tint = ContextCompat.getColor(this, R.color.text_primary);
        tintMenuIcon(menu.findItem(R.id.action_scan), tint);
        tintMenuIcon(menu.findItem(R.id.action_templates), tint);
        return true;
    }

    private static void tintMenuIcon(MenuItem item, int color) {
        if (item == null || item.getIcon() == null) {
            return;
        }
        Drawable wrapped = DrawableCompat.wrap(item.getIcon().mutate());
        DrawableCompat.setTint(wrapped, color);
        item.setIcon(wrapped);
    }

    @Override
    public boolean onPrepareOptionsMenu(Menu menu) {
        int id;
        switch (QrCapacity.clamp(eccIndex)) {
            case QrCapacity.ECC_L:
                id = R.id.ecc_l;
                break;
            case QrCapacity.ECC_Q:
                id = R.id.ecc_q;
                break;
            case QrCapacity.ECC_H:
                id = R.id.ecc_h;
                break;
            default:
                id = R.id.ecc_m;
                break;
        }
        MenuItem ecc = menu.findItem(id);
        if (ecc != null) {
            ecc.setChecked(true);
        }
        MenuItem use = menu.findItem(R.id.action_use);
        if (use != null) {
            String label = PayloadActions.label(this, input.getText().toString());
            use.setVisible(label != null);
            if (label != null) {
                use.setTitle(label);
            }
        }
        return super.onPrepareOptionsMenu(menu);
    }

    @Override
    public boolean onOptionsItemSelected(@NonNull MenuItem item) {
        int id = item.getItemId();
        if (id == R.id.action_scan) {
            Intent intent = new Intent(this, ScanActivity.class);
            intent.putExtra(ScanActivity.EXTRA_RETURN, true);
            scanLauncher.launch(intent);
            UiMotion.applyOpenTransition(this);
            return true;
        }
        if (id == R.id.action_templates) {
            TemplateDialog.show(this, this::setSingleText);
            return true;
        }
        if (id == R.id.action_use) {
            performPrimaryAction(input.getText().toString());
            return true;
        }
        if (id == R.id.action_style) {
            showStyleDialog();
            return true;
        }
        if (id == R.id.action_batch) {
            showBatchDialog();
            return true;
        }
        if (id == R.id.action_history) {
            historyLauncher.launch(new Intent(this, HistoryActivity.class));
            UiMotion.applyOpenTransition(this);
            return true;
        }
        if (id == R.id.action_save) {
            saveImage();
            return true;
        }
        if (id == R.id.action_share) {
            shareImage();
            return true;
        }
        if (id == R.id.action_copy) {
            copyText();
            return true;
        }
        if (id == R.id.ecc_l) {
            setEcc(QrCapacity.ECC_L);
            return true;
        }
        if (id == R.id.ecc_m) {
            setEcc(QrCapacity.ECC_M);
            return true;
        }
        if (id == R.id.ecc_q) {
            setEcc(QrCapacity.ECC_Q);
            return true;
        }
        if (id == R.id.ecc_h) {
            setEcc(QrCapacity.ECC_H);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }

    private void setEcc(int index) {
        eccIndex = QrCapacity.clamp(index);
        QrStyle.setEcc(this, eccIndex);
        QrWidget.refresh(this);
        invalidateOptionsMenu();
        render();
    }

    private boolean showImageMenu(View anchor) {
        PopupMenu popup = new PopupMenu(this, anchor);
        popup.getMenuInflater().inflate(R.menu.menu_list, popup.getMenu());
        popup.setOnMenuItemClickListener(item -> {
            int id = item.getItemId();
            if (id == R.id.copy) {
                copyImage();
                return true;
            }
            if (id == R.id.edit) {
                input.requestFocus();
                InputMethodManager imm =
                        (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                if (imm != null) {
                    imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                }
                return true;
            }
            if (id == R.id.share) {
                shareImage();
                return true;
            }
            if (id == R.id.save) {
                saveImage();
                return true;
            }
            return false;
        });
        popup.show();
        return true;
    }

    // ----------------------------------------------------------------- style

    private void showStyleDialog() {
        boolean customized = QrStyle.foreground(this) != QrStyle.DEFAULT_FG
                || QrStyle.background(this) != QrStyle.DEFAULT_BG
                || QrStyle.hasLogo(this);
        List<String> options = new ArrayList<>();
        options.add(getString(R.string.style_foreground));
        options.add(getString(R.string.style_background));
        options.add(QrStyle.hasLogo(this) ? getString(R.string.style_logo_change)
                : getString(R.string.style_logo_add));
        if (customized) {
            options.add(getString(R.string.style_reset));
        }
        new AlertDialog.Builder(this)
                .setTitle(R.string.style_title)
                .setItems(options.toArray(new String[0]), (dialog, which) -> {
                    if (which == 0) {
                        pickForeground();
                    } else if (which == 1) {
                        pickBackground();
                    } else if (which == 2) {
                        pickLogo();
                    } else {
                        QrStyle.setColors(this, QrStyle.DEFAULT_FG, QrStyle.DEFAULT_BG);
                        QrStyle.clearLogo(this);
                        QrWidget.refresh(this);
                        lastRenderedKey = null;
                        toast(getString(R.string.style_reset_done));
                        render();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void pickForeground() {
        showColorPicker(R.string.style_foreground, R.array.swatch_names, SWATCH_COLORS,
                which -> applyColors(SWATCH_COLORS[which], QrStyle.background(this)));
    }

    private void pickBackground() {
        showColorPicker(R.string.style_background, R.array.background_names, BACKGROUND_COLORS,
                which -> applyColors(QrStyle.foreground(this), BACKGROUND_COLORS[which]));
    }

    private interface ColorSelect {
        void onPick(int index);
    }

    private void showColorPicker(int titleRes, int namesRes, int[] colors, ColorSelect onPick) {
        String[] names = getResources().getStringArray(namesRes);
        final int dotSize = (int) (getResources().getDisplayMetrics().density * 22 + 0.5f);
        final int pad = (int) (getResources().getDisplayMetrics().density * 12 + 0.5f);
        final int stroke = Math.max(1, (int) (getResources().getDisplayMetrics().density + 0.5f));

        ListAdapter adapter = new ArrayAdapter<String>(
                this, android.R.layout.select_dialog_item, android.R.id.text1, names) {
            @NonNull
            @Override
            public View getView(int position, View convertView, @NonNull ViewGroup parent) {
                View row = super.getView(position, convertView, parent);
                TextView tv = row.findViewById(android.R.id.text1);
                if (tv != null && position >= 0 && position < colors.length) {
                    GradientDrawable dot = new GradientDrawable();
                    dot.setShape(GradientDrawable.OVAL);
                    dot.setColor(colors[position]);
                    dot.setStroke(stroke, 0x44888888);
                    dot.setBounds(0, 0, dotSize, dotSize);
                    tv.setCompoundDrawablesRelative(dot, null, null, null);
                    tv.setCompoundDrawablePadding(pad);
                }
                return row;
            }
        };
        new AlertDialog.Builder(this)
                .setTitle(titleRes)
                .setAdapter(adapter, (dialog, which) -> {
                    if (which >= 0 && which < colors.length) {
                        onPick.onPick(which);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void applyColors(int foreground, int background) {
        QrStyle.setColors(this, foreground, background);
        if (!QrEngine.hasEnoughContrast(foreground, background)) {
            toast(getString(R.string.style_low_contrast));
        }
        QrWidget.refresh(this);
        render();
    }

    private void pickLogo() {
        if (!QrStyle.hasLogo(this)) {
            logoLauncher.launch("image/*");
            return;
        }
        String[] items = {
                getString(R.string.style_logo_change),
                getString(R.string.style_logo_remove)
        };
        new AlertDialog.Builder(this)
                .setTitle(R.string.style_logo)
                .setItems(items, (dialog, which) -> {
                    if (which == 0) {
                        logoLauncher.launch("image/*");
                    } else {
                        QrStyle.clearLogo(this);
                        QrWidget.refresh(this);
                        render();
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    // ----------------------------------------------------------------- batch

    private void showBatchDialog() {
        EditText box = new EditText(this);
        box.setHint(R.string.batch_hint);
        box.setGravity(Gravity.TOP | Gravity.START);
        box.setMinLines(6);
        int padding = (int) (getResources().getDisplayMetrics().density * 20 + 0.5f);
        box.setPadding(padding, padding / 2, padding, 0);

        new AlertDialog.Builder(this)
                .setTitle(R.string.batch_title)
                .setView(box)
                .setPositiveButton(R.string.batch_generate, (dialog, which) -> {
                    List<String> entries = new ArrayList<>();
                    int dropped = 0;
                    for (String line : box.getText().toString().split("\n")) {
                        String trimmed = line.trim();
                        if (trimmed.isEmpty()) {
                            continue;
                        }
                        if (entries.size() < BatchExport.MAX_ENTRIES) {
                            entries.add(trimmed);
                        } else {
                            dropped++;
                        }
                    }
                    if (dropped > 0) {
                        toast(getString(R.string.batch_truncated,
                                BatchExport.MAX_ENTRIES, dropped));
                    }
                    if (!entries.isEmpty()) {
                        exportBatch(entries);
                    }
                })
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private void exportBatch(List<String> entries) {
        final int ecc = eccIndex;
        final int foreground = QrStyle.foreground(this);
        final int background = QrStyle.background(this);
        final Context context = getApplicationContext();

        runWork(() -> {
            Bitmap logo = QrStyle.logo(context);
            String message;
            File file = null;
            try {
                BatchExport.Result result = BatchExport.export(context, entries, ecc,
                        foreground, background, logo);
                file = result.file;
                if (result.written == 0) {
                    message = getString(R.string.batch_empty);
                } else {
                    message = getString(R.string.batch_done, result.written, result.skipped);
                }
            } catch (IOException e) {
                message = getString(R.string.batch_failed);
            }
            final String finalMessage = message;
            final File finalFile = file;
            handler.post(() -> {
                if (isFinishing() || isDestroyed()) {
                    return;
                }
                toast(finalMessage);
                if (finalFile != null) {
                    shareFile(finalFile, "application/zip");
                }
            });
        });
    }

    private void shareFile(File file, String mime) {
        Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".provider", file);
        Intent send = new Intent(Intent.ACTION_SEND);
        send.setType(mime);
        send.putExtra(Intent.EXTRA_STREAM, uri);
        send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(send, getString(R.string.menu_share)));
    }

    // ---------------------------------------------------------------- actions

    private void copyText() {
        String text = input.getText().toString();
        if (text.trim().isEmpty()) {
            toast(getString(R.string.nothing_to_share));
            return;
        }
        ClipboardManager clipboard =
                (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null) {
            clipboard.setPrimaryClip(ClipData.newPlainText(getString(R.string.app_name), text));
            toast(getString(R.string.copied));
            recordHistory();
        }
    }

    private void copyImage() {
        if (currentBitmap == null) {
            toast(getString(R.string.nothing_to_share));
            return;
        }
        try {
            Uri uri = uriForPng();
            ClipboardManager clipboard =
                    (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (clipboard != null) {
                clipboard.setPrimaryClip(ClipData.newUri(getContentResolver(),
                        getString(R.string.app_name), uri));
                toast(getString(R.string.copied));
                recordHistory();
            }
        } catch (IOException e) {
            toast(getString(R.string.save_failed));
        }
    }

    private void shareImage() {
        if (currentBitmap == null) {
            toast(getString(R.string.nothing_to_share));
            return;
        }
        try {
            Uri uri = uriForPng();
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("image/png");
            send.putExtra(Intent.EXTRA_STREAM, uri);
            send.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(send, getString(R.string.menu_share)));
            recordHistory();
        } catch (IOException e) {
            toast(getString(R.string.save_failed));
        }
    }

    private void saveImage() {
        if (currentBitmap == null) {
            toast(getString(R.string.nothing_to_share));
            return;
        }
        String name = "qrshare_" + System.currentTimeMillis() + ".png";
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            currentBitmap.compress(Bitmap.CompressFormat.PNG, 100, png);
            launchCreateDocument(png.toByteArray(), "image/png", name, true);
            return;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH,
                Environment.DIRECTORY_PICTURES + "/QRshare");
        Uri uri = null;
        OutputStream out = null;
        try {
            uri = getContentResolver()
                    .insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                toast(getString(R.string.save_failed));
                return;
            }
            out = getContentResolver().openOutputStream(uri);
            if (out == null) {
                getContentResolver().delete(uri, null, null);
                toast(getString(R.string.save_failed));
                return;
            }
            currentBitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
            toast(getString(R.string.saved_to_gallery));
            recordHistory();
        } catch (IOException | SecurityException e) {
            if (uri != null) {
                try {
                    getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) {
                    // Best effort cleanup.
                }
            }
            toast(getString(R.string.save_failed));
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                    // Already reported or irrelevant.
                }
            }
        }
    }

    private void savePackedFile(String payload) {
        byte[] bytes = IntentUtil.unpackFile(payload);
        String mime = IntentUtil.mimeOfFilePayload(payload);
        if (bytes == null) {
            toast(getString(R.string.file_save_failed));
            return;
        }
        String fileName = "qrshare_" + System.currentTimeMillis() + IntentUtil.extensionFor(mime);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            boolean saved = PayloadActions.saveToDownloads(this, bytes, fileName, mime);
            toast(getString(saved ? R.string.file_saved_downloads : R.string.file_save_failed));
            if (saved) {
                recordHistory();
            }
            return;
        }
        launchCreateDocument(bytes,
                mime == null || mime.isEmpty() ? "application/octet-stream" : mime,
                fileName, false);
    }

    private void launchCreateDocument(byte[] bytes, String mime, String fileName,
                                      boolean recordOnSuccess) {
        pendingDocBytes = bytes;
        pendingDocRecordHistory = recordOnSuccess;
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(mime);
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        try {
            createDocLauncher.launch(intent);
        } catch (Exception e) {
            pendingDocBytes = null;
            pendingDocRecordHistory = false;
            toast(getString(R.string.save_failed));
        }
    }

    private void writeDocument(Uri uri, byte[] bytes, boolean record) {
        try {
            OutputStream out = getContentResolver().openOutputStream(uri);
            if (out == null) {
                toast(getString(R.string.save_failed));
                return;
            }
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            toast(getString(record ? R.string.saved_to_gallery : R.string.file_saved));
            if (record) {
                recordHistory();
            }
        } catch (IOException | SecurityException e) {
            toast(getString(record ? R.string.save_failed : R.string.file_save_failed));
        }
    }

    private Uri uriForPng() throws IOException {
        File dir = new File(getCacheDir(), "qrcodes");
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Cannot create the export folder");
        }
        File file = new File(dir, "qr_" + System.currentTimeMillis() + ".png");
        FileOutputStream out = new FileOutputStream(file);
        try {
            currentBitmap.compress(Bitmap.CompressFormat.PNG, 100, out);
        } finally {
            out.close();
        }
        return FileProvider.getUriForFile(this, getPackageName() + ".provider", file);
    }

    private void cleanupCache() {
        File dir = new File(getCacheDir(), "qrcodes");
        File[] files = dir.listFiles();
        if (files == null) {
            return;
        }
        long cutoff = System.currentTimeMillis() - CACHE_MAX_AGE_MS;
        for (File file : files) {
            if (file.lastModified() < cutoff && !file.delete()) {
                // Best effort only.
            }
        }
    }

    private void runWork(Runnable task) {
        try {
            workExecutor.execute(task);
        } catch (RejectedExecutionException ignored) {
            // Activity is shutting down.
        }
    }

    private void toast(String message) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show();
    }
}
