package dev.shomer.probe;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ResolveInfo;
import android.net.Uri;
import android.os.Bundle;
import android.provider.MediaStore;
import android.util.Log;
import android.widget.TextView;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

/** Started with "ask" = get, get-many, get-any, pick, pick-typed, pick-video or view. */
public class Probe extends Activity {
    private static final String GALLERY = "com.shomer.gallery";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView text = new TextView(this);
        text.setText("Probe");
        setContentView(text);
        Intent in = getIntent();
        String action = in.getAction();
        if (Intent.ACTION_SEND.equals(action) || Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            List<Uri> uris = new ArrayList<>();
            if (Intent.ACTION_SEND.equals(action)) uris.add(in.getParcelableExtra(Intent.EXTRA_STREAM));
            else uris.addAll(in.<Uri>getParcelableArrayListExtra(Intent.EXTRA_STREAM));
            report("shared " + in.getType(), uris);
            finish();
            return;
        }
        if (state != null) return;
        Intent out = ask(in.getStringExtra("ask"), in.getStringExtra("uri"));
        boolean answers = false;
        for (ResolveInfo r : getPackageManager().queryIntentActivities(out, 0)) {
            answers |= GALLERY.equals(r.activityInfo.packageName);
        }
        Log.i("PROBE", "gallery answers " + in.getStringExtra("ask") + ": " + answers);
        out.setPackage(GALLERY);
        try {
            startActivityForResult(out, 1);
        } catch (RuntimeException e) {
            Log.i("PROBE", "failed " + e);
        }
    }

    private static Intent ask(String what, String uri) {
        switch (what) {
            case "get": return get("image/*");
            case "get-many":
                return get("image/*").putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
                    .putExtra(Intent.EXTRA_MIME_TYPES, new String[] {"image/*", "video/*"});
            case "get-any": return get("*/*");
            case "pick": return new Intent(Intent.ACTION_PICK, MediaStore.Images.Media.EXTERNAL_CONTENT_URI);
            case "pick-typed": {
                Intent i = new Intent(Intent.ACTION_PICK);
                i.setDataAndType(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "image/*");
                return i;
            }
            case "pick-video": return new Intent(Intent.ACTION_PICK, MediaStore.Video.Media.EXTERNAL_CONTENT_URI);
            default: {
                Intent i = new Intent(Intent.ACTION_VIEW);
                i.setDataAndType(Uri.parse(uri), "image/jpeg");
                return i;
            }
        }
    }

    private static Intent get(String type) {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(type);
        return i;
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data == null ? null : data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        Uri first = data == null ? null : data.getData();
        report("picked code " + result + " data " + (first != null && (uris.isEmpty() || first.equals(uris.get(0)))), uris);
        finish();
    }

    /** This app holds no storage permission: it can read only what it was given leave to. */
    private void report(String what, List<Uri> uris) {
        int readable = 0;
        String types = "";
        for (Uri uri : uris) {
            try (InputStream s = getContentResolver().openInputStream(uri)) {
                if (s.read(new byte[64]) > 0) readable++;
            } catch (Exception e) {
                Log.i("PROBE", "unreadable " + uri + " " + e);
            }
            types += " " + getContentResolver().getType(uri);
        }
        Log.i("PROBE", what + " count " + uris.size() + " readable " + readable + " types" + (types.length() > 200 ? "..." : types));
    }
}
