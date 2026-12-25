package com.wchung.qrshare;

import android.app.Activity;
import android.text.InputType;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;

/** Two-step picker that fills a validated form and hands back a ready-made payload. */
public final class TemplateDialog {

    public interface Callback {
        void onPayload(String payload);
    }

    private static final int[] TITLES = {
            R.string.template_wifi,
            R.string.template_contact,
            R.string.template_upi,
            R.string.template_event,
            R.string.template_geo,
            R.string.template_email,
            R.string.template_sms,
            R.string.template_tel,
            R.string.template_totp
    };

    private static final int[] FIELDS = {
            R.array.fields_wifi,
            R.array.fields_contact,
            R.array.fields_upi,
            R.array.fields_event,
            R.array.fields_geo,
            R.array.fields_email,
            R.array.fields_sms,
            R.array.fields_tel,
            R.array.fields_totp
    };

    private TemplateDialog() {
    }

    public static void show(Activity activity, Callback callback) {
        String[] names = new String[TITLES.length];
        for (int i = 0; i < TITLES.length; i++) {
            names[i] = activity.getString(TITLES[i]);
        }
        new AlertDialog.Builder(activity)
                .setTitle(R.string.template_title)
                .setItems(names, (dialog, which) -> showForm(activity, which, callback))
                .setNegativeButton(R.string.cancel, null)
                .show();
    }

    private static void showForm(Activity activity, int which, Callback callback) {
        String[] labels = activity.getResources().getStringArray(FIELDS[which]);
        final EditText[] inputs = new EditText[labels.length];

        LinearLayout container = new LinearLayout(activity);
        container.setOrientation(LinearLayout.VERTICAL);
        int horizontal = dp(activity, 20);
        container.setPadding(horizontal, dp(activity, 8), horizontal, dp(activity, 8));

        Spinner wifiSecurity = null;
        CheckBox wifiHidden = null;

        for (int i = 0; i < labels.length; i++) {
            if (which == 0 && i == 2) {
                TextView secLabel = new TextView(activity);
                secLabel.setText(R.string.template_security);
                secLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f);
                secLabel.setPadding(0, dp(activity, 8), 0, dp(activity, 2));
                container.addView(secLabel);

                wifiSecurity = new Spinner(activity);
                ArrayAdapter<CharSequence> adapter = ArrayAdapter.createFromResource(
                        activity, R.array.wifi_security_options,
                        android.R.layout.simple_spinner_item);
                adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
                wifiSecurity.setAdapter(adapter);
                container.addView(wifiSecurity, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                continue;
            }
            if (which == 0 && i == 3) {
                wifiHidden = new CheckBox(activity);
                wifiHidden.setText(R.string.template_hidden_network);
                container.addView(wifiHidden, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT));
                continue;
            }

            EditText field = new EditText(activity);
            field.setHint(labels[i]);
            field.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
            field.setInputType(inputTypeFor(which, i));
            inputs[i] = field;
            container.addView(field, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }

        ScrollView scroll = new ScrollView(activity);
        scroll.addView(container);

        final Spinner finalSecurity = wifiSecurity;
        final CheckBox finalHidden = wifiHidden;

        final AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle(TITLES[which])
                .setView(scroll)
                .setPositiveButton(R.string.add, null)
                .setNegativeButton(R.string.cancel, null)
                .create();

        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE)
                .setOnClickListener(v -> {
                    String[] values = new String[inputs.length];
                    for (int i = 0; i < inputs.length; i++) {
                        if (inputs[i] != null) {
                            inputs[i].setError(null);
                            values[i] = inputs[i].getText().toString();
                        } else {
                            values[i] = "";
                        }
                    }
                    if (which == 0) {
                        values[2] = finalSecurity == null ? "WPA"
                                : String.valueOf(finalSecurity.getSelectedItem());
                        values[3] = (finalHidden != null && finalHidden.isChecked())
                                ? "yes" : "no";
                    }
                    if (!validate(activity, which, inputs, values)) {
                        return;
                    }
                    callback.onPayload(build(which, values));
                    dialog.dismiss();
                }));
        dialog.show();
    }

    private static int inputTypeFor(int which, int index) {
        switch (which) {
            case 0: // Wi-Fi
                if (index == 1) {
                    return InputType.TYPE_CLASS_TEXT
                            | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                }
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            case 1: // Contact
                if (index == 1) {
                    return InputType.TYPE_CLASS_PHONE;
                }
                if (index == 2) {
                    return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
                }
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_WORDS;
            case 2: // UPI
                if (index == 0) {
                    return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
                }
                if (index == 2) {
                    return InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL;
                }
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
            case 3: // Event
                if (index == 2 || index == 3) {
                    return InputType.TYPE_CLASS_DATETIME | InputType.TYPE_DATETIME_VARIATION_NORMAL;
                }
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
            case 4: // Geo
                return InputType.TYPE_CLASS_NUMBER
                        | InputType.TYPE_NUMBER_FLAG_DECIMAL
                        | InputType.TYPE_NUMBER_FLAG_SIGNED;
            case 5: // Email
                if (index == 0) {
                    return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS;
                }
                if (index == 2) {
                    return InputType.TYPE_CLASS_TEXT
                            | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
                }
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
            case 6: // SMS
                if (index == 0) {
                    return InputType.TYPE_CLASS_PHONE;
                }
                return InputType.TYPE_CLASS_TEXT
                        | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                        | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES;
            case 7: // Tel
                return InputType.TYPE_CLASS_PHONE;
            case 8: // TOTP
                if (index == 0) {
                    return InputType.TYPE_CLASS_TEXT
                            | InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                            | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS
                            | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS;
                }
                return InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
            default:
                return InputType.TYPE_CLASS_TEXT;
        }
    }

    private static boolean validate(Activity activity, int which, EditText[] inputs, String[] values) {
        if (values[0].trim().isEmpty()) {
            inputs[0].setError(activity.getString(R.string.error_required));
            inputs[0].requestFocus();
            return false;
        }
        switch (which) {
            case 2: // UPI
                if (!values[0].trim().contains("@")) {
                    inputs[0].setError(activity.getString(R.string.error_invalid_upi));
                    inputs[0].requestFocus();
                    return false;
                }
                if (!Payloads.isValidAmount(values[2])) {
                    inputs[2].setError(activity.getString(R.string.error_invalid_amount));
                    inputs[2].requestFocus();
                    return false;
                }
                return true;
            case 3: // Event
                if (!Payloads.isValidEventDateInput(values[2])) {
                    inputs[2].setError(activity.getString(R.string.error_invalid_date));
                    inputs[2].requestFocus();
                    return false;
                }
                if (!Payloads.isValidEventDateInput(values[3])) {
                    inputs[3].setError(activity.getString(R.string.error_invalid_date));
                    inputs[3].requestFocus();
                    return false;
                }
                return true;
            case 4: // Geo
                if (!Payloads.isValidCoordinate(values[0], -90.0d, 90.0d)) {
                    inputs[0].setError(activity.getString(R.string.error_invalid_lat));
                    inputs[0].requestFocus();
                    return false;
                }
                if (!Payloads.isValidCoordinate(values[1], -180.0d, 180.0d)) {
                    inputs[1].setError(activity.getString(R.string.error_invalid_lon));
                    inputs[1].requestFocus();
                    return false;
                }
                return true;
            case 5: // Email
                if (!values[0].trim().contains("@")) {
                    inputs[0].setError(activity.getString(R.string.error_invalid_email));
                    inputs[0].requestFocus();
                    return false;
                }
                return true;
            case 8: // TOTP
                if (!Payloads.isValidBase32(values[0])) {
                    inputs[0].setError(activity.getString(R.string.error_invalid_totp));
                    inputs[0].requestFocus();
                    return false;
                }
                return true;
            default:
                return true;
        }
    }

    static String build(int which, String[] values) {
        switch (which) {
            case 0:
                return Payloads.wifi(values[0], values[1], values[2], isYes(values[3]));
            case 1:
                return Payloads.vcard(values[0], values[1], values[2], values[3]);
            case 2:
                return Payloads.upi(values[0], values[1], values[2], values[3]);
            case 3:
                return Payloads.event(values[0], values[1], values[2], values[3]);
            case 4:
                return Payloads.geo(values[0], values[1]);
            case 5:
                return Payloads.mailto(values[0], values[1], values[2]);
            case 6:
                return Payloads.sms(values[0], values[1]);
            case 7:
                return Payloads.tel(values[0]);
            case 8:
                return Payloads.totp(values[0], values[1], values[2]);
            default:
                return values[0];
        }
    }

    private static boolean isYes(String value) {
        String v = value == null ? "" : value.trim();
        return v.equalsIgnoreCase("yes") || v.equalsIgnoreCase("y") || v.equalsIgnoreCase("true");
    }

    private static int dp(Activity activity, int value) {
        return (int) (activity.getResources().getDisplayMetrics().density * value + 0.5f);
    }
}
