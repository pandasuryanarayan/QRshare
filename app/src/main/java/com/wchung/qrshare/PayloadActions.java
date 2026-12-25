package com.wchung.qrshare;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipDescription;
import android.content.ClipboardManager;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.PersistableBundle;
import android.provider.CalendarContract;
import android.provider.ContactsContract;
import android.provider.MediaStore;
import android.provider.Settings;
import android.widget.Toast;

import java.io.IOException;
import java.io.OutputStream;

/** Turns a decoded payload into the action a user actually wants to take. */
public final class PayloadActions {

    private PayloadActions() {
    }

    /** @return a button label, or null when there is nothing sensible to do. */
    public static String label(Context context, String payload) {
        String kind = Payloads.schemeOf(payload);
        switch (kind) {
            case "link":
                return context.getString(R.string.action_open_link);
            case "phone":
                return context.getString(R.string.action_call);
            case "email":
                return context.getString(R.string.action_email);
            case "sms":
                return context.getString(R.string.action_sms);
            case "location":
                return context.getString(R.string.action_map);
            case "upi":
                return context.getString(R.string.action_upi);
            case "wifi":
                return context.getString(R.string.action_wifi);
            case "contact":
                return context.getString(R.string.action_contact);
            case "event":
                return context.getString(R.string.action_event);
            case "2fa":
                return context.getString(R.string.action_2fa);
            case "file":
                return context.getString(R.string.action_save_file);
            default:
                return null;
        }
    }

    public static boolean perform(Activity activity, String payload) {
        String kind = Payloads.schemeOf(payload);
        try {
            switch (kind) {
                case "wifi":
                    return openWifi(activity, payload);
                case "contact":
                    return addContact(activity, payload);
                case "event":
                    return addEvent(activity, payload);
                case "link":
                case "phone":
                case "email":
                case "sms":
                case "location":
                case "upi":
                case "2fa":
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(payload.trim())));
                    return true;
                default:
                    return false;
            }
        } catch (ActivityNotFoundException e) {
            Toast.makeText(activity, R.string.no_app_for_action, Toast.LENGTH_SHORT).show();
            return false;
        } catch (Exception e) {
            Toast.makeText(activity, R.string.unreadable_data, Toast.LENGTH_SHORT).show();
            return false;
        }
    }

    /**
     * Android has no API to join a network silently, so the useful thing is to
     * put the password on the clipboard (marked sensitive on API 33+) and open
     * the Wi-Fi picker.
     */
    private static boolean openWifi(Activity activity, String payload) {
        String ssid = Payloads.wifiSsid(payload);
        String password = Payloads.wifiPassword(payload);
        ClipboardManager clipboard =
                (ClipboardManager) activity.getSystemService(Context.CLIPBOARD_SERVICE);
        if (clipboard != null && password != null && !password.isEmpty()) {
            ClipData clip = ClipData.newPlainText(activity.getString(R.string.app_name), password);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                PersistableBundle extras = new PersistableBundle();
                extras.putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true);
                clip.getDescription().setExtras(extras);
            }
            clipboard.setPrimaryClip(clip);
        }
        Intent intent = new Intent(Settings.ACTION_WIFI_SETTINGS);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        activity.startActivity(intent);
        String message = password == null || password.isEmpty()
                ? activity.getString(R.string.wifi_open, ssid)
                : activity.getString(R.string.wifi_open_with_password, ssid);
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show();
        return true;
    }

    private static boolean addContact(Activity activity, String payload) {
        Intent intent = new Intent(Intent.ACTION_INSERT, ContactsContract.Contacts.CONTENT_URI);
        intent.putExtra(ContactsContract.Intents.Insert.NAME, Payloads.vcardField(payload, "FN"));
        intent.putExtra(ContactsContract.Intents.Insert.PHONE, Payloads.vcardField(payload, "TEL"));
        intent.putExtra(ContactsContract.Intents.Insert.EMAIL, Payloads.vcardField(payload, "EMAIL"));
        String org = Payloads.vcardField(payload, "ORG");
        if (!org.isEmpty()) {
            intent.putExtra(ContactsContract.Intents.Insert.COMPANY, org);
        }
        activity.startActivity(intent);
        return true;
    }

    private static boolean addEvent(Activity activity, String payload) {
        Intent intent = new Intent(Intent.ACTION_INSERT, CalendarContract.Events.CONTENT_URI);
        intent.putExtra(CalendarContract.Events.TITLE, Payloads.eventField(payload, "SUMMARY"));
        String location = Payloads.eventField(payload, "LOCATION");
        if (!location.isEmpty()) {
            intent.putExtra(CalendarContract.Events.EVENT_LOCATION, location);
        }
        long start = Payloads.eventDateMillis(Payloads.eventField(payload, "DTSTART"));
        if (start > 0L) {
            intent.putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, start);
        }
        long end = Payloads.eventDateMillis(Payloads.eventField(payload, "DTEND"));
        if (end > 0L) {
            intent.putExtra(CalendarContract.EXTRA_EVENT_END_TIME, end);
        }
        activity.startActivity(intent);
        return true;
    }

    /** Saves bytes into Downloads/QRshare on Android 10+. Returns true on success. */
    public static boolean saveToDownloads(Context context, byte[] bytes, String fileName, String mime) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return false;
        }
        ContentValues values = new ContentValues();
        values.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
        values.put(MediaStore.Downloads.MIME_TYPE,
                mime == null || mime.isEmpty() ? "application/octet-stream" : mime);
        values.put(MediaStore.Downloads.RELATIVE_PATH,
                Environment.DIRECTORY_DOWNLOADS + "/QRshare");
        Uri uri = null;
        try {
            uri = context.getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                return false;
            }
            OutputStream out = context.getContentResolver().openOutputStream(uri);
            if (out == null) {
                context.getContentResolver().delete(uri, null, null);
                return false;
            }
            try {
                out.write(bytes);
            } finally {
                out.close();
            }
            return true;
        } catch (IOException | SecurityException e) {
            if (uri != null) {
                try {
                    context.getContentResolver().delete(uri, null, null);
                } catch (Exception ignored) {
                    // Best effort cleanup.
                }
            }
            return false;
        }
    }
}
