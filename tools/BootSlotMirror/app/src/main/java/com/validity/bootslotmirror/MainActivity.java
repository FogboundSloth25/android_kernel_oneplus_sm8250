package com.validity.bootslotmirror;

import android.app.Activity;
import android.app.AlertDialog;
import android.os.Bundle;
import android.graphics.Typeface;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private TextView statusView;
    private Button transferButton;
    private String slotInfo;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
        checkSlots();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 24, 28, 24);

        TextView title = new TextView(this);
        title.setText("Boot Slot Mirror");
        title.setTextSize(24);
        title.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        title.setTextColor(0xff102027);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView description = new TextView(this);
        description.setText("Читает boot из активного слота и переносит его в неактивный после OTA.");
        description.setTextSize(15);
        description.setTextColor(0xff455A64);
        LinearLayout.LayoutParams descriptionParams = new LinearLayout.LayoutParams(-1, -2);
        descriptionParams.topMargin = 10;
        root.addView(description, descriptionParams);

        transferButton = new Button(this);
        transferButton.setText("Перенести текущий boot");
        transferButton.setAllCaps(false);
        transferButton.setEnabled(false);
        transferButton.setOnClickListener(v -> confirmAndTransfer());
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(-1, -2);
        buttonParams.topMargin = 18;
        root.addView(transferButton, buttonParams);

        TextView logLabel = new TextView(this);
        logLabel.setText("Проверка и результат:");
        logLabel.setTextSize(14);
        logLabel.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        logLabel.setTextColor(0xff263238);
        LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(-1, -2);
        labelParams.topMargin = 18;
        root.addView(logLabel, labelParams);

        statusView = new TextView(this);
        statusView.setTextSize(13);
        statusView.setTextColor(0xff263238);
        statusView.setTypeface(Typeface.MONOSPACE);
        statusView.setGravity(Gravity.START);
        statusView.setText("Проверяю root и слоты...");

        ScrollView scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.addView(statusView);
        LinearLayout.LayoutParams scrollParams = new LinearLayout.LayoutParams(-1, 0, 1f);
        scrollParams.topMargin = 8;
        root.addView(scrollView, scrollParams);

        setContentView(root);
    }

    private void checkSlots() {
        executor.execute(() -> {
            CommandResult result = runAsRoot(slotInfoScript());
            runOnUiThread(() -> {
                appendStatus(result.output);
                if (result.exitCode == 0) {
                    slotInfo = result.output;
                    transferButton.setEnabled(true);
                } else {
                    transferButton.setEnabled(false);
                    appendStatus("\nНельзя продолжать: исправь root/слоты и перезапусти приложение.");
                }
            });
        });
    }

    private void confirmAndTransfer() {
        if (slotInfo == null) {
            appendStatus("Слоты ещё не проверены.");
            return;
        }

        new AlertDialog.Builder(this)
                .setTitle("Перезаписать неактивный boot?")
                .setMessage("Будет прочитан текущий boot и полностью перезаписан boot в другом слоте.\n\n"
                        + "OTA уже должна быть установлена. Не перезагружай устройство до завершения проверки.\n\n"
                        + slotInfo)
                .setNegativeButton("Отмена", null)
                .setPositiveButton("Записать", (dialog, which) -> transfer())
                .show();
    }

    private void transfer() {
        transferButton.setEnabled(false);
        appendStatus("\nЗапускаю чтение и запись...\n");
        executor.execute(() -> {
            CommandResult result = runAsRoot(transferScript());
            runOnUiThread(() -> {
                appendStatus(result.output);
                if (result.exitCode == 0) {
                    appendStatus("\nГОТОВО: boot записан и прочитан обратно, SHA-256 совпал.");
                    transferButton.setText("Повторить перенос");
                    transferButton.setEnabled(true);
                } else {
                    appendStatus("\nОШИБКА: запись или проверка не завершилась. Перезагрузка не выполнялась.");
                    transferButton.setEnabled(true);
                }
            });
        });
    }

    private void appendStatus(String text) {
        statusView.append(text.endsWith("\n") ? text : text + "\n");
    }

    private String slotInfoScript() {
        return "set -eu\n"
                + "uid=$(id -u)\n"
                + "[ \"$uid\" = 0 ] || { echo 'ERROR: root is not available'; exit 77; }\n"
                + "suffix=$(getprop ro.boot.slot_suffix)\n"
                + "if [ \"$suffix\" != '_a' ] && [ \"$suffix\" != '_b' ]; then\n"
                + "  current=$(/system/bin/bootctl get-current-slot 2>/dev/null || true)\n"
                + "  case \"$current\" in 0) suffix=_a ;; 1) suffix=_b ;; *) echo 'ERROR: cannot determine active slot'; exit 78 ;; esac\n"
                + "fi\n"
                + "if [ \"$suffix\" = '_a' ]; then other=_b; else other=_a; fi\n"
                + "source=/dev/block/by-name/boot$suffix\n"
                + "target=/dev/block/by-name/boot$other\n"
                + "[ -e \"$source\" ] || { echo \"ERROR: missing $source\"; exit 79; }\n"
                + "[ -e \"$target\" ] || { echo \"ERROR: missing $target\"; exit 80; }\n"
                + "source_real=$(readlink -f \"$source\")\n"
                + "target_real=$(readlink -f \"$target\")\n"
                + "[ \"$source_real\" != \"$target_real\" ] || { echo 'ERROR: source and target are the same block device'; exit 81; }\n"
                + "echo 'ROOT: OK'\n"
                + "echo \"ACTIVE_SLOT: $suffix\"\n"
                + "echo \"INACTIVE_SLOT: $other\"\n"
                + "echo \"SOURCE: $source ($source_real)\"\n"
                + "echo \"TARGET: $target ($target_real)\"\n";
    }

    private String transferScript() {
        String cache = getCacheDir().getAbsolutePath();
        return "set -eu\n"
                + "uid=$(id -u)\n"
                + "[ \"$uid\" = 0 ] || { echo 'ERROR: root is not available'; exit 77; }\n"
                + "suffix=$(getprop ro.boot.slot_suffix)\n"
                + "if [ \"$suffix\" != '_a' ] && [ \"$suffix\" != '_b' ]; then\n"
                + "  current=$(/system/bin/bootctl get-current-slot 2>/dev/null || true)\n"
                + "  case \"$current\" in 0) suffix=_a ;; 1) suffix=_b ;; *) echo 'ERROR: cannot determine active slot'; exit 78 ;; esac\n"
                + "fi\n"
                + "if [ \"$suffix\" = '_a' ]; then other=_b; else other=_a; fi\n"
                + "source=/dev/block/by-name/boot$suffix\n"
                + "target=/dev/block/by-name/boot$other\n"
                + "[ -e \"$source\" ] || { echo \"ERROR: missing $source\"; exit 79; }\n"
                + "[ -e \"$target\" ] || { echo \"ERROR: missing $target\"; exit 80; }\n"
                + "source_real=$(readlink -f \"$source\")\n"
                + "target_real=$(readlink -f \"$target\")\n"
                + "[ \"$source_real\" != \"$target_real\" ] || { echo 'ERROR: source and target are the same block device'; exit 81; }\n"
                + "source_capacity=$(blockdev --getsize64 \"$source\" 2>/dev/null || echo 0)\n"
                + "target_capacity=$(blockdev --getsize64 \"$target\" 2>/dev/null || echo 0)\n"
                + "[ \"$source_capacity\" -gt 0 ] || { echo 'ERROR: cannot read source capacity'; exit 82; }\n"
                + "[ \"$target_capacity\" -ge \"$source_capacity\" ] || { echo 'ERROR: target boot partition is smaller than source'; exit 83; }\n"
                + "mkdir -p '" + shellQuote(cache) + "'\n"
                + "snapshot='" + shellQuote(cache) + "/current-boot.bin'\n"
                + "verify='" + shellQuote(cache) + "/written-boot.bin'\n"
                + "rm -f \"$snapshot\" \"$verify\"\n"
                + "echo 'READ CURRENT BOOT: started'\n"
                + "dd if=\"$source\" of=\"$snapshot\" bs=4M 2>/dev/null\n"
                + "source_bytes=$(stat -c %s \"$snapshot\")\n"
                + "source_hash=$(sha256sum \"$snapshot\" | awk '{print $1}')\n"
                + "echo \"READ CURRENT BOOT: OK, bytes=$source_bytes, sha256=$source_hash\"\n"
                + "echo \"WRITE INACTIVE BOOT: $target\"\n"
                + "dd if=\"$snapshot\" of=\"$target\" bs=4M conv=fsync 2>/dev/null\n"
                + "sync\n"
                + "echo 'WRITE INACTIVE BOOT: dd and sync completed'\n"
                + "echo 'VERIFY WRITE: reading inactive boot back'\n"
                + "dd if=\"$target\" of=\"$verify\" bs=4M 2>/dev/null\n"
                + "verify_bytes=$(stat -c %s \"$verify\")\n"
                + "verify_hash=$(sha256sum \"$verify\" | awk '{print $1}')\n"
                + "echo \"VERIFY READ: bytes=$verify_bytes, sha256=$verify_hash\"\n"
                + "[ \"$source_bytes\" = \"$verify_bytes\" ] || { echo 'ERROR: byte count mismatch after write'; rm -f \"$snapshot\" \"$verify\"; exit 84; }\n"
                + "[ \"$source_hash\" = \"$verify_hash\" ] || { echo 'ERROR: SHA-256 mismatch after write'; rm -f \"$snapshot\" \"$verify\"; exit 85; }\n"
                + "echo 'VERIFY WRITE: MATCH'\n"
                + "rm -f \"$snapshot\" \"$verify\"\n";
    }

    private static String shellQuote(String value) {
        return "'" + value.replace("'", "'\\''") + "'";
    }

    private static CommandResult runAsRoot(String script) {
        StringBuilder output = new StringBuilder();
        try {
            Process process = new ProcessBuilder("su", "-c", script)
                    .redirectErrorStream(true)
                    .start();
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getInputStream()))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    output.append(line).append('\n');
                }
            }
            return new CommandResult(process.waitFor(), output.toString());
        } catch (Exception e) {
            return new CommandResult(127, "ERROR: cannot execute root command: " + e.getMessage() + '\n');
        }
    }

    @Override
    protected void onDestroy() {
        executor.shutdownNow();
        super.onDestroy();
    }

    private static final class CommandResult {
        final int exitCode;
        final String output;

        CommandResult(int exitCode, String output) {
            this.exitCode = exitCode;
            this.output = output;
        }
    }
}
