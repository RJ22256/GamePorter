package com.gameporter.factory;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.DocumentsContract;
import android.provider.Settings;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * GamePorter's only screen:
 *  1. Engine: pick and install Winlator Mali or Cmod, and the "install apps" permission.
 *  2. New game app: name, .exe, icon, settings, then Build & install.
 *  3. Your game apps: play, edit, rebuild, remove.
 * The UI is built in code (no XML layouts) to keep the project small.
 */
public class MainActivity extends Activity implements Installer.Listener {

    private static final int REQ_EXE = 1;
    private static final int REQ_ICON = 2;
    private static final String ENGINE_TAG = "engine:";

    private static final String[] SCREEN_LABELS = {"Container default", "800 × 600", "1024 × 768", "1280 × 720",
            "1280 × 800 (16:10)", "1366 × 768", "1600 × 900", "1920 × 1080", "1920 × 1200 (1200p, fills 16:10)", "2340 × 1080",
            "2560 × 1600 (16:10)", "2960 × 1848 (16:10)"};
    private static final String[] SCREEN_VALUES = {"", "800x600", "1024x768", "1280x720",
            "1280x800", "1366x768", "1600x900", "1920x1080", "1920x1200", "2340x1080",
            "2560x1600", "2960x1848"};
    private static final String[] FPS_LABELS = {"Off", "30 fps", "40 fps", "45 fps", "60 fps"};
    private static final int[] FPS_VALUES = {0, 30, 40, 45, 60};
    private static final String[] DX_LABELS = {"Container default", "DXVK (DirectX 8–11 via Vulkan)", "VKD3D (DirectX 12)", "WineD3D (OpenGL, most compatible)"};
    private static final String[] DX_VALUES = {"", "dxvk", "vkd3d", "wined3d"};
    private static final String[] BOX_LABELS = {"Container default", "Stability", "Compatibility", "Intermediate", "Performance"};
    private static final String[] BOX_VALUES = {"", "STABILITY", "COMPATIBILITY", "INTERMEDIATE", "PERFORMANCE"};

    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private GameStore store;

    private float dp;
    private boolean dark;
    private int textSecondary, accent, warn, error, cardColour;

    private ScrollView scroll;
    // Engine card
    private TextView engineStatus;
    private Button engineInstallBtn, engineOpenBtn, engineFilesBtn;
    private ProgressBar engineProgress;
    private LinearLayout permissionRow;
    // Form card
    private LinearLayout formCard;
    private TextView formTitle, winPathNote, packagePreview, buildStatus;
    private EditText nameField, exePathField, winPathField, containerField, argsField, envField, enginePkgField, engineActivityField;
    private ImageView iconPreview;
    private CheckBox fitBox, stretchBox;
    private Spinner screenSpinner, dxSpinner, boxSpinner, fpsSpinner, formEngineSpinner, engineSpinner;
    private TextView engineHelp;
    private boolean settingEngineFields;
    private LinearLayout advanced;
    private Button buildBtn, advancedBtn;
    private ProgressBar buildProgress;
    // Games card
    private LinearLayout gamesList;

    private Bitmap iconSource;          // null = initials tile
    private String editingPackage;      // non-null while editing an existing game
    private boolean winPathTouched;     // user typed their own Windows path
    private boolean settingWinPath;
    private boolean busy;

    // ================================================================== lifecycle

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        store = new GameStore(this);
        dp = getResources().getDisplayMetrics().density;
        dark = (getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES;
        textSecondary = dark ? 0xFFAAB0BC : 0xFF5F6673;
        accent = 0xFF6D4AFF;
        warn = dark ? 0xFFF5B83D : 0xFFA35F00;
        error = 0xFFE5484D;
        cardColour = dark ? 0xFF1E1F24 : 0xFFFFFFFF;
        setContentView(buildUi());
        if (getActionBar() != null) getActionBar().hide(); // the screen has its own title
        Installer.setListener(this);
        updateIconPreview();
        updatePackagePreview();
        updateWinPathNote();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Installer.setListener(this);
        refreshEngine();
        refreshGames();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        Installer.setListener(null);
        worker.shutdown();
    }

    // ================================================================== UI construction

    private View buildUi() {
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(dark ? 0xFF121316 : 0xFFF2F3F7);
        scroll.setFitsSystemWindows(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int pad = px(16);
        root.setPadding(pad, pad, pad, px(40));
        scroll.addView(root);

        TextView title = text("GamePorter", 26, true);
        root.addView(title);
        TextView subtitle = small("Turn a Windows game into its own Android app, with its own name and icon. "
                + "Games run through a Winlator engine.");
        subtitle.setPadding(0, px(2), 0, px(12));
        root.addView(subtitle);

        root.addView(buildEngineCard());
        formCard = buildFormCard();
        root.addView(formCard);
        root.addView(buildGamesCard());
        return scroll;
    }

    private View buildEngineCard() {
        LinearLayout card = card();
        card.addView(heading("1 · Engine"));
        TextView chip = small("This device: " + Engine.chipName() + ". Recommended: " + Engine.recommended().name + ".");
        card.addView(chip);
        engineSpinner = spinner(presetLabels(false));
        engineSpinner.setSelection(indexOf(Engine.selected(this)));
        engineSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                Engine.Preset p = Engine.PRESETS[position];
                if (p == Engine.selected(MainActivity.this) && engineStatus.getText().length() > 0) return;
                Engine.select(MainActivity.this, p);
                refreshEngine();
                if (editingPackage == null) formEngineSpinner.setSelection(position);
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        card.addView(engineSpinner);
        engineStatus = text("", 15, false);
        card.addView(engineStatus);

        engineProgress = new ProgressBar(this, null, 0, android.R.style.Widget_DeviceDefault_ProgressBar_Horizontal);
        engineProgress.setVisibility(View.GONE);
        card.addView(engineProgress, matchWrap());

        engineInstallBtn = button("Download & install", v -> downloadEngine());
        engineOpenBtn = button("Open engine", v -> openEngine());
        card.addView(row(engineInstallBtn, engineOpenBtn));
        engineFilesBtn = button("Give it \"All files access\"", v -> openEngineFileAccess());
        card.addView(engineFilesBtn);

        permissionRow = new LinearLayout(this);
        permissionRow.setOrientation(LinearLayout.VERTICAL);
        TextView permText = text("GamePorter isn't allowed to install apps yet.", 14, false);
        permText.setTextColor(warn);
        permissionRow.addView(permText);
        permissionRow.addView(button("Allow installing apps", v -> openInstallPermission()));
        card.addView(permissionRow);

        engineHelp = small("");
        engineHelp.setPadding(0, px(8), 0, 0);
        TextView help = engineHelp;
        card.addView(help);
        return card;
    }

    private LinearLayout buildFormCard() {
        LinearLayout card = card();
        formTitle = heading("2 · New game app");
        card.addView(formTitle);

        nameField = field("Game name, e.g. Hollow Knight", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS);
        card.addView(label("Name"));
        card.addView(nameField);
        nameField.addTextChangedListener(watcher(() -> {
            updatePackagePreview();
            if (iconSource == null) updateIconPreview();
        }));

        card.addView(label("Game .exe"));
        card.addView(button("Choose .exe file", v -> pickExe()));
        exePathField = field("/storage/emulated/0/Download/Games/MyGame/game.exe", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(exePathField);
        exePathField.addTextChangedListener(watcher(this::onExePathChanged));

        card.addView(label("Path inside Windows"));
        winPathField = field("D:\\Games\\MyGame\\game.exe", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        card.addView(winPathField);
        winPathField.addTextChangedListener(watcher(() -> {
            if (!settingWinPath) winPathTouched = true;
            updateWinPathNote();
        }));
        winPathNote = small("");
        card.addView(winPathNote);

        card.addView(label("Icon"));
        iconPreview = new ImageView(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(px(18));
        shape.setColor(Color.GRAY);
        iconPreview.setBackground(shape);
        iconPreview.setClipToOutline(true);
        LinearLayout iconButtons = new LinearLayout(this);
        iconButtons.setOrientation(LinearLayout.VERTICAL);
        iconButtons.addView(button("Choose picture", v -> pickIcon()));
        iconButtons.addView(button("Use initials", v -> {
            iconSource = null;
            updateIconPreview();
        }));
        LinearLayout iconRow = new LinearLayout(this);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px(80), px(80));
        ip.setMarginEnd(px(16));
        iconRow.addView(iconPreview, ip);
        iconRow.addView(iconButtons, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(iconRow);
        fitBox = checkBox("Show the whole picture (don't crop it to the icon shape)");
        fitBox.setOnCheckedChangeListener((b, c) -> updateIconPreview());
        card.addView(fitBox);

        card.addView(label("Engine"));
        formEngineSpinner = spinner(presetLabels(true));
        formEngineSpinner.setSelection(indexOf(Engine.selected(this)));
        formEngineSpinner.setOnItemSelectedListener(new android.widget.AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(android.widget.AdapterView<?> parent, View view, int position, long id) {
                if (position < Engine.PRESETS.length && !settingEngineFields) {
                    settingEngineFields = true;
                    enginePkgField.setText(Engine.PRESETS[position].packageName);
                    engineActivityField.setText(Engine.PRESETS[position].activity);
                    settingEngineFields = false;
                }
                onExePathChanged();
            }

            @Override
            public void onNothingSelected(android.widget.AdapterView<?> parent) {}
        });
        card.addView(formEngineSpinner);

        card.addView(label("Container number in the engine"));
        containerField = field("1", InputType.TYPE_CLASS_NUMBER);
        containerField.setText("1");
        card.addView(containerField);

        advancedBtn = button("Advanced settings ▾", v -> toggleAdvanced());
        card.addView(advancedBtn);
        advanced = new LinearLayout(this);
        advanced.setOrientation(LinearLayout.VERTICAL);
        advanced.setVisibility(View.GONE);
        advanced.addView(small("Leave these on \"Container default\" unless a game needs something different."));
        advanced.addView(label("Screen resolution"));
        screenSpinner = spinner(SCREEN_LABELS);
        advanced.addView(screenSpinner);
        advanced.addView(label("DirectX translation"));
        dxSpinner = spinner(DX_LABELS);
        advanced.addView(dxSpinner);
        advanced.addView(label("Box64 preset (x86 → ARM translation)"));
        boxSpinner = spinner(BOX_LABELS);
        advanced.addView(boxSpinner);
        advanced.addView(label("Launch arguments"));
        argsField = field("e.g. -windowed -nointro", InputType.TYPE_CLASS_TEXT);
        advanced.addView(argsField);
        advanced.addView(label("Frame-rate cap (DXVK 1.9 or newer)"));
        fpsSpinner = spinner(FPS_LABELS);
        advanced.addView(fpsSpinner);
        advanced.addView(label("Extra environment variables"));
        envField = field("e.g. DXVK_HUD=fps MESA_EXTENSION_MAX_YEAR=2003", InputType.TYPE_CLASS_TEXT);
        advanced.addView(envField);
        stretchBox = checkBox("Stretch to fill the screen");
        advanced.addView(stretchBox);
        advanced.addView(label("Engine app ID (for other Winlator forks)"));
        Engine.Preset startEngine = Engine.selected(this);
        enginePkgField = field(startEngine.packageName, InputType.TYPE_CLASS_TEXT);
        enginePkgField.setText(startEngine.packageName);
        enginePkgField.addTextChangedListener(watcher(this::onEngineFieldsEdited));
        advanced.addView(enginePkgField);
        advanced.addView(label("Engine game screen"));
        engineActivityField = field(startEngine.activity, InputType.TYPE_CLASS_TEXT);
        engineActivityField.setText(startEngine.activity);
        advanced.addView(engineActivityField);
        card.addView(advanced);

        packagePreview = small("");
        packagePreview.setPadding(0, px(12), 0, px(4));
        card.addView(packagePreview);

        buildBtn = button("Build & install", v -> onBuildClicked());
        buildBtn.setBackgroundTintList(ColorStateList.valueOf(accent));
        buildBtn.setTextColor(Color.WHITE);
        Button clearBtn = button("Clear", v -> clearForm());
        LinearLayout actions = new LinearLayout(this);
        actions.addView(buildBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 2));
        actions.addView(clearBtn, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        card.addView(actions);

        buildProgress = new ProgressBar(this, null, 0, android.R.style.Widget_DeviceDefault_ProgressBar_Horizontal);
        buildProgress.setIndeterminate(true);
        buildProgress.setVisibility(View.GONE);
        card.addView(buildProgress, matchWrap());
        buildStatus = text("", 14, false);
        card.addView(buildStatus);
        return card;
    }

    private View buildGamesCard() {
        LinearLayout card = card();
        card.addView(heading("3 · Your game apps"));
        gamesList = new LinearLayout(this);
        gamesList.setOrientation(LinearLayout.VERTICAL);
        card.addView(gamesList);
        return card;
    }

    // ================================================================== engine

    private void refreshEngine() {
        if (engineProgress.getVisibility() == View.VISIBLE) return; // download in progress
        Engine.Preset engine = Engine.selected(this);
        String version = Engine.installedVersion(this, engine.packageName);
        if (version == null) {
            engineStatus.setText(engine.name + " isn't installed yet.");
            engineInstallBtn.setText("Download & install");
        } else {
            engineStatus.setText(engine.name + " " + version + " is installed ✓");
            engineInstallBtn.setText("Update / reinstall");
        }
        engineHelp.setText("Made for " + engine.forChips + ". First time only: after installing, open "
                + engine.name + " and let it finish setting up. Make sure it has a container (its number is in "
                + "its name, e.g. \"Container-1\") and give it \"All files access\". Without these it closes "
                + "straight away when a game app starts it."
                + (engine == Engine.MALI ? " In the container's DXVK settings, pick 1.10.3 so the frame-rate cap works." : "")
                + (engine == Engine.WINSYS ? " New WinSys containers default to 1920 × 1200 and precompile each game's shaders from its second launch on." : ""));
        engineOpenBtn.setEnabled(version != null);
        engineFilesBtn.setEnabled(version != null);
        engineInstallBtn.setEnabled(true);
        permissionRow.setVisibility(getPackageManager().canRequestPackageInstalls() ? View.GONE : View.VISIBLE);
    }

    private void downloadEngine() {
        if (!getPackageManager().canRequestPackageInstalls()) {
            askInstallPermission();
            return;
        }
        Engine.Preset engine = Engine.selected(this);
        engineBusy("Checking GitHub for the newest " + engine.name + "…");
        worker.execute(() -> {
            try {
                List<Engine.Asset> apks = Engine.latestApks(engine);
                ui.post(() -> {
                    engineIdle();
                    chooseEngineApk(apks);
                });
            } catch (Exception e) {
                ui.post(() -> {
                    engineIdle();
                    engineError("Couldn't reach GitHub", e);
                });
            }
        });
    }

    private void chooseEngineApk(List<Engine.Asset> apks) {
        if (apks.isEmpty()) {
            engineError("No APK in the newest release", null);
            return;
        }
        if (apks.size() == 1) {
            Engine.Asset a = apks.get(0);
            dialog().setTitle("Install " + a.release + "?")
                    .setMessage(a.name + " (" + mb(a.size) + ") from GitHub.")
                    .setPositiveButton("Download", (d, w) -> downloadEngineApk(a))
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        String[] names = new String[apks.size()];
        for (int i = 0; i < names.length; i++) names[i] = apks.get(i).name + "  (" + mb(apks.get(i).size) + ")";
        dialog().setTitle(apks.get(0).release + ": pick a version")
                .setItems(names, (d, which) -> downloadEngineApk(apks.get(which)))
                .setNegativeButton("Cancel", null).show();
    }

    private void downloadEngineApk(Engine.Asset asset) {
        engineBusy("Downloading " + asset.name + "…");
        engineProgress.setIndeterminate(asset.size <= 0);
        engineProgress.setMax(1000);
        worker.execute(() -> {
            try {
                File apk = new File(getCacheDir(), "engine.apk");
                Engine.download(asset.url, apk, (done, total) -> ui.post(() -> {
                    long t = total > 0 ? total : asset.size;
                    if (t > 0) engineProgress.setProgress((int) (done * 1000 / t));
                    engineStatus.setText("Downloading… " + mb(done) + (t > 0 ? " of " + mb(t) : ""));
                }));
                ui.post(() -> engineStatus.setText("Installing…"));
                Installer.install(this, apk, ENGINE_TAG + Engine.selected(this).name);
                ui.post(() -> {
                    engineIdle();
                    engineStatus.setText("Confirm the install when Android asks.");
                });
            } catch (Exception e) {
                ui.post(() -> {
                    engineIdle();
                    engineError("Download failed", e);
                });
            }
        });
    }

    private void engineBusy(String message) {
        engineStatus.setText(message);
        engineProgress.setIndeterminate(true);
        engineProgress.setVisibility(View.VISIBLE);
        engineInstallBtn.setEnabled(false);
    }

    private void engineIdle() {
        engineProgress.setVisibility(View.GONE);
        refreshEngine();
    }

    private void engineError(String title, Exception e) {
        dialog().setTitle(title)
                .setMessage((e == null ? "" : describe(e) + "\n\n")
                        + "You can also download the APK yourself from the engine's releases page and install it.")
                .setPositiveButton("Open releases page", (d, w) -> openUrl(Engine.selected(this).releasesPage))
                .setNegativeButton("Close", null).show();
    }

    private void openEngine() {
        Engine.Preset engine = Engine.selected(this);
        Intent i = getPackageManager().getLaunchIntentForPackage(engine.packageName);
        if (i != null) startActivity(i);
        else toast(engine.name + " isn't installed");
    }

    /** The engine needs this to read your game folders and the game apps' launch files. */
    private void openEngineFileAccess() {
        Uri pkg = Uri.parse("package:" + Engine.selected(this).packageName);
        try {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, pkg));
                return;
            }
        } catch (Exception ignored) {
        }
        startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg));
    }

    private void askInstallPermission() {
        dialog().setTitle("Allow GamePorter to install apps")
                .setMessage("GamePorter installs the engine and the game apps it builds. On the next screen, "
                        + "turn on \"Allow from this source\", then come back.")
                .setPositiveButton("Open settings", (d, w) -> openInstallPermission())
                .setNegativeButton("Not now", null).show();
    }

    private void openInstallPermission() {
        startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
    }

    // ================================================================== form

    private void pickExe() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
        i.putExtra(DocumentsContract.EXTRA_INITIAL_URI,
                DocumentsContract.buildDocumentUri("com.android.externalstorage.documents", "primary:Download"));
        startActivityForResult(i, REQ_EXE);
    }

    private void pickIcon() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*");
        startActivityForResult(i, REQ_ICON);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null || data.getData() == null) return;
        Uri uri = data.getData();
        if (requestCode == REQ_EXE) {
            String path = StoragePaths.fromPickerUri(this, uri);
            if (path == null) {
                dialog().setTitle("Couldn't tell where that file is")
                        .setMessage("Open the picker's ☰ menu and browse from your phone's internal storage "
                                + "(not \"Recent\" or a cloud app), or type the file's path in the box.")
                        .setPositiveButton("OK", null).show();
                return;
            }
            winPathTouched = false;
            exePathField.setText(path);
            if (nameField.getText().toString().trim().isEmpty()) {
                File f = new File(path);
                File parent = f.getParentFile();
                String suggestion = parent != null && !parent.getAbsolutePath().equals(StoragePaths.downloadsRoot())
                        ? parent.getName() : f.getName().replaceAll("(?i)\\.exe$", "");
                nameField.setText(suggestion);
            }
        } else if (requestCode == REQ_ICON) {
            worker.execute(() -> {
                try {
                    Bitmap bmp = GameIcons.loadSquare(getContentResolver(), uri);
                    ui.post(() -> {
                        iconSource = bmp;
                        updateIconPreview();
                    });
                } catch (Exception e) {
                    ui.post(() -> toast("Couldn't use that picture: " + describe(e)));
                }
            });
        }
    }

    private void onExePathChanged() {
        if (!winPathTouched) {
            Engine.Preset engine = formEngine();
            String win = StoragePaths.toWindowsPath(exePathField.getText().toString(), engine != null && engine.internalStorageIsF);
            settingWinPath = true;
            winPathField.setText(win == null ? "" : win);
            settingWinPath = false;
        }
        updateWinPathNote();
    }

    private void updateWinPathNote() {
        String exe = exePathField.getText().toString().trim();
        String win = winPathField.getText().toString().trim();
        if (exe.isEmpty() && win.isEmpty()) {
            Engine.Preset engine = formEngine();
            winPathNote.setText(engine != null && engine.internalStorageIsF
                    ? "Tip: " + engine.name + " sees Download as D: and your whole internal storage as F:."
                    : "Tip: put your game folders inside Download. The engine sees Download as drive D:.");
            winPathNote.setTextColor(textSecondary);
        } else if (win.isEmpty()) {
            winPathNote.setText("The engine can't see this folder through its default drives. "
                    + "Move the game folder into Download, or add a drive for its folder in the container's "
                    + "settings in the engine and type the Windows path above (e.g. G:\\MyGame\\game.exe).");
            winPathNote.setTextColor(warn);
        } else if (!win.matches("(?i)^[A-Z]:\\\\.+")) {
            winPathNote.setText("A Windows path starts with a drive letter, like D:\\Games\\game.exe");
            winPathNote.setTextColor(error);
        } else if (!win.toLowerCase(Locale.ROOT).matches(".*\\.(exe|bat|lnk|msi)$")) {
            winPathNote.setText("That doesn't end in .exe. It'll still be tried, but check it's the game's program file.");
            winPathNote.setTextColor(warn);
        } else {
            winPathNote.setText("✓ The game will start from " + win);
            winPathNote.setTextColor(textSecondary);
        }
    }

    private void updatePackagePreview() {
        String name = nameField.getText().toString().trim();
        String pkg = editingPackage != null ? editingPackage : ApkFactory.packageFor(name.isEmpty() ? "?" : name);
        packagePreview.setText("App ID: " + pkg + (editingPackage != null ? " (updates the existing app)" : ""));
    }

    private void updateIconPreview() {
        Bitmap src = iconSource != null ? iconSource : GameIcons.letterTile(nameField.getText().toString().trim());
        iconPreview.setImageBitmap(GameIcons.preview(src, fitBox.isChecked(), px(80)));
    }

    private void toggleAdvanced() {
        boolean show = advanced.getVisibility() != View.VISIBLE;
        advanced.setVisibility(show ? View.VISIBLE : View.GONE);
        advancedBtn.setText(show ? "Advanced settings ▴" : "Advanced settings ▾");
    }

    /** Reads and checks the form. Returns null (and points at the problem) if something's missing. */
    private Game readForm() {
        Game g = new Game();
        g.name = nameField.getText().toString().trim();
        if (g.name.isEmpty()) return invalid(nameField, "Give the game a name");
        g.androidExePath = exePathField.getText().toString().trim();
        g.windowsExePath = winPathField.getText().toString().trim();
        if (!g.windowsExePath.matches("(?i)^[A-Z]:\\\\.+")) {
            return invalid(winPathField, g.windowsExePath.isEmpty()
                    ? "Needs a Windows path (see the note below)" : "Should look like D:\\Games\\game.exe");
        }
        try {
            g.containerId = Integer.parseInt(containerField.getText().toString().trim());
            if (g.containerId < 1) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            return invalid(containerField, "A number like 1");
        }
        g.packageName = editingPackage != null ? editingPackage : ApkFactory.packageFor(g.name);
        g.iconFit = fitBox.isChecked();
        g.screenSize = SCREEN_VALUES[screenSpinner.getSelectedItemPosition()];
        g.dxwrapper = DX_VALUES[dxSpinner.getSelectedItemPosition()];
        g.box64Preset = BOX_VALUES[boxSpinner.getSelectedItemPosition()];
        g.execArgs = argsField.getText().toString().trim();
        g.fullscreenStretched = stretchBox.isChecked();
        g.fpsCap = FPS_VALUES[fpsSpinner.getSelectedItemPosition()];
        g.envVars = envField.getText().toString().trim();
        String enginePkg = enginePkgField.getText().toString().trim();
        String engineAct = engineActivityField.getText().toString().trim();
        Engine.Preset fallback = Engine.selected(this);
        g.enginePackage = enginePkg.isEmpty() ? fallback.packageName : enginePkg;
        g.engineActivity = engineAct.isEmpty() ? fallback.activity : engineAct;
        return g;
    }

    private Game invalid(EditText field, String message) {
        field.setError(message);
        field.requestFocus();
        scroll.post(() -> scroll.smoothScrollTo(0, formCard.getTop() + field.getTop() - px(48)));
        return null;
    }

    private void fillForm(Game g) {
        editingPackage = g.packageName;
        formTitle.setText("2 · Edit " + g.name);
        nameField.setText(g.name);
        winPathTouched = true;
        exePathField.setText(g.androidExePath);
        settingWinPath = true;
        winPathField.setText(g.windowsExePath);
        settingWinPath = false;
        containerField.setText(String.valueOf(g.containerId));
        fitBox.setChecked(g.iconFit);
        select(screenSpinner, SCREEN_VALUES, g.screenSize);
        select(dxSpinner, DX_VALUES, g.dxwrapper);
        select(boxSpinner, BOX_VALUES, g.box64Preset);
        argsField.setText(g.execArgs);
        stretchBox.setChecked(g.fullscreenStretched);
        fpsSpinner.setSelection(indexOf(FPS_VALUES, g.fpsCap));
        envField.setText(g.envVars);
        settingEngineFields = true;
        enginePkgField.setText(g.enginePackage);
        engineActivityField.setText(g.engineActivity);
        Engine.Preset preset = Engine.byPackage(g.enginePackage);
        formEngineSpinner.setSelection(preset != null ? indexOf(preset) : Engine.PRESETS.length);
        settingEngineFields = false;
        iconSource = store.icon(g.packageName);
        updateIconPreview();
        updatePackagePreview();
        updateWinPathNote();
        buildStatus.setText("");
        scroll.post(() -> scroll.smoothScrollTo(0, formCard.getTop()));
    }

    private void clearForm() {
        editingPackage = null;
        formTitle.setText("2 · New game app");
        nameField.setText("");
        winPathTouched = false;
        exePathField.setText("");
        settingWinPath = true;
        winPathField.setText("");
        settingWinPath = false;
        containerField.setText("1");
        fitBox.setChecked(false);
        screenSpinner.setSelection(0);
        dxSpinner.setSelection(0);
        boxSpinner.setSelection(0);
        argsField.setText("");
        stretchBox.setChecked(false);
        fpsSpinner.setSelection(0);
        envField.setText("");
        Engine.Preset engine = Engine.selected(this);
        settingEngineFields = true;
        enginePkgField.setText(engine.packageName);
        engineActivityField.setText(engine.activity);
        formEngineSpinner.setSelection(indexOf(engine));
        settingEngineFields = false;
        iconSource = null;
        nameField.setError(null);
        winPathField.setError(null);
        updateIconPreview();
        updatePackagePreview();
        updateWinPathNote();
        buildStatus.setText("");
    }

    // ================================================================== building

    private void onBuildClicked() {
        if (busy) return;
        Game g = readForm();
        if (g == null) return;
        if (!getPackageManager().canRequestPackageInstalls()) {
            askInstallPermission();
            return;
        }
        if (Engine.installedVersion(this, g.enginePackage) == null) {
            dialog().setTitle("Engine not installed yet")
                    .setMessage("The game app will be built, but it can't start the game until its engine ("
                            + g.enginePackage + ") is installed (section 1).")
                    .setPositiveButton("Build anyway", (d, w) -> buildAndInstall(g, iconFor(g)))
                    .setNegativeButton("Cancel", null).show();
            return;
        }
        buildAndInstall(g, iconFor(g));
    }

    private Bitmap iconFor(Game g) {
        return iconSource != null ? iconSource : GameIcons.letterTile(g.name);
    }

    private void buildAndInstall(Game g, Bitmap icon) {
        setBusy(true, "Building " + g.name + "…", false);
        worker.execute(() -> {
            try {
                File work = new File(getCacheDir(), "build");
                if (!work.isDirectory() && !work.mkdirs()) throw new IllegalStateException("Can't create " + work);
                File template = new File(work, "template.apk");
                try (InputStream in = getAssets().open("template.apk"); OutputStream out = new FileOutputStream(template)) {
                    byte[] buf = new byte[64 * 1024];
                    int n;
                    while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                }

                ApkFactory.Spec spec = new ApkFactory.Spec();
                spec.packageName = g.packageName;
                spec.label = g.name;
                spec.versionCode = (int) (System.currentTimeMillis() / 60_000L); // always newer, so rebuilds update
                spec.gameJson = g.appConfig().toString(2).getBytes(StandardCharsets.UTF_8);
                spec.icons = (role, w, h) -> GameIcons.renderLayer(icon, role, w, h, g.iconFit);
                File unsigned = new File(work, "unsigned.apk");
                ApkFactory.build(template, unsigned, spec);

                status("Signing…");
                SigningKey key = SigningKey.loadOrCreate(new File(getFilesDir(), "signing"));
                File signed = new File(work, g.packageName + ".apk");
                ApkSigning.sign(unsigned, signed, key);
                //noinspection ResultOfMethodCallIgnored
                unsigned.delete();

                store.save(g, icon);
                status("Installing…");
                Installer.install(this, signed, g.name);
                ui.post(() -> {
                    setBusy(false, "Confirm the install when Android asks.", false);
                    refreshGames();
                });
            } catch (Throwable e) {
                ui.post(() -> {
                    setBusy(false, "Build failed: " + describe(e), true);
                    dialog().setTitle("Build failed").setMessage(describe(e)).setPositiveButton("OK", null).show();
                });
            }
        });
    }

    private void status(String message) {
        ui.post(() -> buildStatus.setText(message));
    }

    private void setBusy(boolean b, String message, boolean isError) {
        busy = b;
        buildBtn.setEnabled(!b);
        buildProgress.setVisibility(b ? View.VISIBLE : View.GONE);
        buildStatus.setText(message == null ? "" : message);
        buildStatus.setTextColor(isError ? error : textSecondary);
    }

    @Override
    public void onInstallResult(String label, boolean success, String message) {
        if (label != null && label.startsWith(ENGINE_TAG)) {
            String engineName = label.substring(ENGINE_TAG.length());
            refreshEngine();
            if (success) {
                dialog().setTitle(engineName + " installed")
                        .setMessage("Open it once now and let it finish setting up (it unpacks its Windows files, "
                                + "which takes a minute). Allow it \"All files access\" and check it has a container. "
                                + "Then come back here to make game apps.")
                        .setPositiveButton("Open " + engineName, (d, w) -> openEngine())
                        .setNegativeButton("Later", null).show();
            } else {
                engineStatus.setText(message);
            }
            return;
        }
        if (success) {
            buildStatus.setText("✓ " + label + " is installed. Find it in your app drawer.");
            buildStatus.setTextColor(textSecondary);
        } else {
            buildStatus.setText(label + ": " + message);
            buildStatus.setTextColor(error);
        }
        refreshGames();
    }

    // ================================================================== game list

    private void refreshGames() {
        gamesList.removeAllViews();
        List<Game> games = store.all();
        if (games.isEmpty()) {
            gamesList.addView(small("No game apps yet. Make one above."));
            return;
        }
        for (Game g : games) gamesList.addView(gameRow(g));
    }

    private View gameRow(Game g) {
        boolean installed = Engine.installedVersion(this, g.packageName) != null;
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(0, px(10), 0, px(6));

        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        GradientDrawable shape = new GradientDrawable();
        shape.setCornerRadius(px(12));
        shape.setColor(Color.GRAY);
        icon.setBackground(shape);
        icon.setClipToOutline(true);
        Bitmap src = store.icon(g.packageName);
        icon.setImageBitmap(GameIcons.preview(src != null ? src : GameIcons.letterTile(g.name), g.iconFit, px(48)));
        LinearLayout.LayoutParams ip = new LinearLayout.LayoutParams(px(48), px(48));
        ip.setMarginEnd(px(12));
        top.addView(icon, ip);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.addView(text(g.name, 16, true));
        TextView sub = small((installed ? "Installed" : "Not installed") + " · " + g.windowsExePath);
        sub.setSingleLine(true);
        sub.setEllipsize(android.text.TextUtils.TruncateAt.MIDDLE);
        texts.addView(sub);
        top.addView(texts, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        row.addView(top);

        LinearLayout actions = new LinearLayout(this);
        Button play = smallButton("Play", v -> {
            Intent launch = getPackageManager().getLaunchIntentForPackage(g.packageName);
            if (launch != null) startActivity(launch);
            else toast(g.name + " isn't installed. Tap Rebuild.");
        });
        play.setEnabled(installed);
        actions.addView(play);
        actions.addView(smallButton("Edit", v -> fillForm(g)));
        actions.addView(smallButton("Rebuild", v -> {
            if (busy) return;
            if (!getPackageManager().canRequestPackageInstalls()) {
                askInstallPermission();
                return;
            }
            Bitmap stored = store.icon(g.packageName);
            buildAndInstall(g, stored != null ? stored : GameIcons.letterTile(g.name));
            scroll.post(() -> scroll.smoothScrollTo(0, formCard.getBottom() - scroll.getHeight() / 2));
        }));
        actions.addView(smallButton("Remove", v -> dialog().setTitle("Remove " + g.name + "?")
                .setMessage(installed ? "This uninstalls the app. Your game files aren't touched." : "Removes it from this list.")
                .setPositiveButton("Remove", (d, w) -> {
                    store.remove(g.packageName);
                    if (installed) startActivity(new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + g.packageName)));
                    if (g.packageName.equals(editingPackage)) clearForm();
                    refreshGames();
                })
                .setNegativeButton("Cancel", null).show()));
        row.addView(actions);
        return row;
    }

    // ================================================================== small helpers

    private LinearLayout card() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        int pad = px(16);
        card.setPadding(pad, pad, pad, pad);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(cardColour);
        bg.setCornerRadius(px(16));
        card.setBackground(bg);
        card.setElevation(px(1));
        LinearLayout.LayoutParams lp = matchWrap();
        lp.bottomMargin = px(14);
        card.setLayoutParams(lp);
        return card;
    }

    private TextView heading(String s) {
        TextView t = text(s, 18, true);
        t.setPadding(0, 0, 0, px(8));
        return t;
    }

    private TextView label(String s) {
        TextView t = text(s, 13, true);
        t.setTextColor(textSecondary);
        t.setPadding(0, px(12), 0, px(2));
        return t;
    }

    private TextView small(String s) {
        TextView t = text(s, 13, false);
        t.setTextColor(textSecondary);
        return t;
    }

    private TextView text(String s, float sp, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        if (bold) t.setTypeface(Typeface.create(Typeface.DEFAULT, Typeface.BOLD));
        return t;
    }

    private EditText field(String hint, int inputType) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setInputType(inputType);
        e.setSingleLine(true);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        return e;
    }

    private Button button(String label, View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setOnClickListener(onClick);
        return b;
    }

    private Button smallButton(String label, View.OnClickListener onClick) {
        Button b = new Button(this, null, 0, android.R.style.Widget_DeviceDefault_Button_Borderless_Small);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(accent);
        b.setOnClickListener(onClick);
        return b;
    }

    private CheckBox checkBox(String label) {
        CheckBox c = new CheckBox(this);
        c.setText(label);
        return c;
    }

    private Spinner spinner(String[] labels) {
        Spinner s = new Spinner(this);
        s.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, labels));
        return s;
    }

    private String[] presetLabels(boolean withCustom) {
        Engine.Preset rec = Engine.recommended();
        String[] labels = new String[Engine.PRESETS.length + (withCustom ? 1 : 0)];
        for (int i = 0; i < Engine.PRESETS.length; i++) {
            Engine.Preset p = Engine.PRESETS[i];
            labels[i] = p.name + " · " + p.forChips + (p == rec ? " · recommended" : "");
        }
        if (withCustom) labels[labels.length - 1] = "Custom (set the app ID in Advanced settings)";
        return labels;
    }

    private static int indexOf(Engine.Preset preset) {
        for (int i = 0; i < Engine.PRESETS.length; i++) if (Engine.PRESETS[i] == preset) return i;
        return 0;
    }

    private static int indexOf(int[] values, int value) {
        for (int i = 0; i < values.length; i++) if (values[i] == value) return i;
        return 0;
    }

    /** The engine picked in the form, or null when it's a custom one. */
    private Engine.Preset formEngine() {
        int pos = formEngineSpinner == null ? 0 : formEngineSpinner.getSelectedItemPosition();
        return pos < Engine.PRESETS.length ? Engine.PRESETS[pos] : Engine.byPackage(enginePkgField.getText().toString().trim());
    }

    private void onEngineFieldsEdited() {
        if (settingEngineFields || formEngineSpinner == null) return;
        Engine.Preset p = Engine.byPackage(enginePkgField.getText().toString().trim());
        settingEngineFields = true;
        formEngineSpinner.setSelection(p != null ? indexOf(p) : Engine.PRESETS.length);
        settingEngineFields = false;
    }

    private static void select(Spinner s, String[] values, String value) {
        for (int i = 0; i < values.length; i++) {
            if (values[i].equals(value)) {
                s.setSelection(i);
                return;
            }
        }
        s.setSelection(0);
    }

    private LinearLayout row(View... views) {
        LinearLayout r = new LinearLayout(this);
        for (View v : views) r.addView(v, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        return r;
    }

    private static LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private static TextWatcher watcher(Runnable r) {
        return new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { r.run(); }
        };
    }

    private AlertDialog.Builder dialog() {
        return new AlertDialog.Builder(this);
    }

    private void openUrl(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception e) {
            toast("No browser found");
        }
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }

    private static String describe(Throwable e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? e.getClass().getSimpleName() : m;
    }

    private static String mb(long bytes) {
        return String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0);
    }

    private int px(float dps) {
        return Math.round(dps * dp);
    }
}
