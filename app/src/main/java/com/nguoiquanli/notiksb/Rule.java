package com.nguoiquanli.notiksb;

import android.service.notification.StatusBarNotification;
import java.util.Objects;
import org.json.JSONException;
import org.json.JSONObject;

final class Rule {
    static final int CHANNEL = 1, ID = 2, TAG = 4;
    final int userId, mask, id;
    final String pkg, tag, channel;

    Rule(int userId, String pkg, int mask, int id, String tag, String channel) {
        this.userId = userId;
        this.pkg = pkg;
        this.mask = mask;
        this.id = id;
        this.tag = tag;
        this.channel = channel;
    }

    static Rule from(StatusBarNotification s, int mask) {
        return new Rule(s.getUserId(), s.getPackageName(), mask,
                s.getId(), s.getTag(), s.getNotification().getChannelId());
    }

    boolean matches(StatusBarNotification s) {
        if (!pkg.equals(s.getPackageName()) || userId != s.getUserId()) return false;
        if ((mask & CHANNEL) != 0 && !Objects.equals(channel, s.getNotification().getChannelId())) return false;
        if ((mask & ID) != 0 && id != s.getId()) return false;
        return (mask & TAG) == 0 || Objects.equals(tag, s.getTag());
    }

    static Rule parse(String encoded) throws JSONException {
        JSONObject j = new JSONObject(encoded);
        return new Rule(j.getInt("u"), j.getString("p"), CHANNEL | ID | TAG, j.getInt("i"),
                j.isNull("t") ? null : j.getString("t"),
                j.isNull("c") ? null : j.getString("c"));
    }

    String encode() {
        try {
            JSONObject j = new JSONObject();
            j.put("u", userId);
            j.put("p", pkg);
            j.put("m", mask);
            j.put("i", id);
            j.put("t", tag == null ? JSONObject.NULL : tag);
            j.put("c", channel == null ? JSONObject.NULL : channel);
            return j.toString();
        } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
    }

    @Override public boolean equals(Object obj) {
        if (!(obj instanceof Rule)) return false;
        Rule r = (Rule) obj;
        return userId == r.userId && pkg.equals(r.pkg) && mask == r.mask
                && ((mask & ID) == 0 || id == r.id)
                && ((mask & CHANNEL) == 0 || Objects.equals(channel, r.channel))
                && ((mask & TAG) == 0 || Objects.equals(tag, r.tag));
    }

    @Override public int hashCode() {
        return Objects.hash(userId, pkg, mask, (mask & ID) == 0 ? 0 : id,
                (mask & CHANNEL) == 0 ? null : channel, (mask & TAG) == 0 ? null : tag);
    }
}
