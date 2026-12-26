package fi.gtrxac.discord;

import android.util.Log;

import java.util.Vector;

import cc.nnproject.json.JSONArray;
import cc.nnproject.json.JSONObject;
import fi.gtrxac.discord.core.model.ChannelThread;
import fi.gtrxac.discord.core.model.GuildMember;
import fi.gtrxac.discord.core.model.Message;
import fi.gtrxac.discord.core.model.User;
import fi.gtrxac.discord.core.util.LRUCache;

public class GuildMemberCache extends LRUCache {
    private static final String TAG = "GuildMemberCache";
    private static final int CACHE_SIZE = 50;
    public boolean activeRequest;
    private Account account;

    public GuildMemberCache(Account acc) {
        super(CACHE_SIZE);
        account = acc;
    }

    private void fetch(long guildId, Vector userIds) {
        JSONObject reqData = new JSONObject();
        reqData.put("guild_id", guildId);

        JSONArray requestIds = new JSONArray();

        // Populate requestIds with authors and recipients of all userIds that
        // are currently loaded and that don't have guild member data fetched
        for (int i = 0; userIds != null && i < userIds.size(); i++) {
            Object obj = userIds.elementAt(i);
            if (obj instanceof Long) {
                long userId = ((Long) obj).longValue();
                if (requestIds.indexOf(Long.toString(userId)) == -1 && !has(guildId, userId)) {
                    requestIds.add(Long.toString(userId));
                }
            } else if (obj instanceof ChannelThread) {
                ChannelThread thread = (ChannelThread) obj;
                if (requestIds.indexOf(Long.toString(thread.ownerID)) == -1 && !has(guildId, thread.ownerID)) {
                    requestIds.add(Long.toString(thread.ownerID));
                }
            } else if (obj instanceof Message) {
                Message msg = (Message) obj;
                long userId = msg.author.id;

                if (requestIds.indexOf(Long.toString(userId)) == -1 && !has(guildId, msg.author)) {
                    requestIds.add(Long.toString(userId));
                }

                if (msg.reply == null) continue;
                userId = msg.reply.author.id;

                if (requestIds.indexOf(Long.toString(userId)) == -1 &&
                    !has(guildId, msg.reply.author)) {
                    requestIds.add(Long.toString(userId));
                }
            } else {
                continue;
            }
        }

        reqData.put("user_ids", requestIds);

        Log.d(TAG, "Requesting " + requestIds.size() + " guild members for guild " + guildId);

        if (requestIds.size() == 0) {
            activeRequest = false;
            return;
        }

        JSONObject msg = new JSONObject();
        msg.put("op", 8);
        msg.put("d", reqData);
        account.gateway.send(msg);
    }

    public boolean active() {
        return account.gatewayActive();
    }

    public GuildMember get(long guildId, long userId, Vector userIds) {
        if (!active() || guildId == 0) return null;

        long key = userId + guildId;

        GuildMember result = (GuildMember) super.get(key);
        if (result != null) return result;
        if (cache.containsKey(key)) return null;

        Log.d(TAG, "Member " + userId + " not cached for guild " + guildId);

        if (!activeRequest) {
            activeRequest = true;
            fetch(guildId, userIds);
        }
        return null;
    }

    public GuildMember get(long guildId, User user, Vector userIds) {
        GuildMember member = get(guildId, user.id, userIds);
        if (member != null) return member;
        return new GuildMember(user);
    }

    public boolean has(long guildId, long userId, boolean def) {
        if (!active()) return def;
        return cache.containsKey(userId + guildId);
    }

    public boolean has(long guildId, long userId) {
        return has(guildId, userId, false);
    }

    public boolean has(long guildId, User user, boolean def) {
        return has(guildId, user.id, def);
    }

    public boolean has(long guildId, User user) {
        return has(guildId, user.id, false);
    }
}
