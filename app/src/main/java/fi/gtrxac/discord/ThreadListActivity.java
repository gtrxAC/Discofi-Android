package fi.gtrxac.discord;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Spannable;
import android.text.SpannableStringBuilder;
import android.text.style.StyleSpan;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.Menu;
import android.view.MenuInflater;
import android.view.MenuItem;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.AdapterView;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Vector;

import cc.nnproject.json.JSONObject;
import cc.nnproject.json.JSONArray;
import fi.gtrxac.discord.core.model.Channel;
import fi.gtrxac.discord.core.model.ChannelThread;
import fi.gtrxac.discord.core.model.Guild;
import fi.gtrxac.discord.core.model.GuildMember;
import fi.gtrxac.discord.core.model.Message;

/**
 * Shows a guild's channels grouped by category.
 */
public class ThreadListActivity extends Activity implements GatewayListener {
    private static final String TAG = "ThreadList";

    private Account account;
    private long guildId;
    private Vector guildRoles;
    private long channelId;
    private Vector threads;
    private Vector rows;
    private ListView threadList;

    public void onCreate(Bundle savedInstanceState) {
        Theme.load(this);
        super.onCreate(savedInstanceState);
        this.requestWindowFeature(Window.FEATURE_PROGRESS);
        setContentView(R.layout.activity_channel_list);

        account = Accounts.getActive();

        if (account == null) {
            Log.w(TAG, "No active account, finishing");
            finish();
            return;
        }

        account.guildMemberCache.activeRequest = false;

        guildId = getIntent().getLongExtra("guildId", 0);
        channelId = getIntent().getLongExtra("channelId", 0);
        Log.d(TAG, "Showing channel " + channelId + " on guild " + guildId);
        String channelName = getIntent().getStringExtra("channelName");
        if (channelName != null) setTitle(channelName);

        threadList = (ListView) findViewById(R.id.channelList);
        rows = new Vector();

        threadList.setAdapter(new ThreadListAdapter(this));
        threadList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                Row row = (Row) rows.elementAt(position);

                ChannelThread thread = row.thread;
                account.unreadManager.markRead(thread);
                Settings.save(ThreadListActivity.this);
                row.unread = false;
                row.mentions = 0;
                ((ThreadListAdapter) threadList.getAdapter()).notifyDataSetChanged();

                Log.d(TAG, "Opening thread " + thread.id + " (" + thread.getRawName() + ")");

                Intent intent = new Intent(ThreadListActivity.this, ChatActivity.class);
                intent.putExtra("guildId", guildId);
                intent.putExtra("channelId", thread.id);
                intent.putExtra("parentId", channelId);
                intent.putExtra("channelName", thread.getNameForTitle());
                intent.putExtra("isThread", true);
                intent.putExtra("threadLocked", thread.locked);
                intent.putExtra("threadArchived", thread.archived);
                startActivity(intent);
            }
        });

        loadThreads(guildId, channelId, false);
    }

    private void loadThreads(final long guildId, final long channelId, final boolean refresh) {
        Log.d(TAG, "Loading threads for channel " + channelId + " (refresh=" + refresh + ")");
        showProgress(true);

        new Thread() {
            @Override
            public void run() {
                try {
                    // If gateway is active, subscribe to typing events for this server, if not
                    // already subscribed
                    if (account.gatewayActive() &&
                        account.subscribedGuilds.indexOf(guildId) == -1) {
                        JSONObject subGuild = new JSONObject();
                        subGuild.put("typing", true);

                        JSONObject subList = new JSONObject();
                        subList.put(Long.toString(guildId), subGuild);

                        JSONObject subData = new JSONObject();
                        subData.put("subscriptions", subList);

                        JSONObject subMsg = new JSONObject();
                        subMsg.put("op", 37);
                        subMsg.put("d", subData);

                        account.gateway.send(subMsg);
                        account.subscribedGuilds.addElement(guildId);
                        Log.d(TAG, "Subscribed to typing events for guild " + guildId);
                    }

                    guildRoles = account.getGuildRoles(guildId);

                    Vector cachedThreads = account.channelCache.getThreads(channelId);
                    if (cachedThreads != null && !refresh) {
                        threads = cachedThreads;
                    }
                    else {
                        threads = account.getChannelThreads(channelId);
                        account.channelCache.setThreads(channelId, threads);
                    }

                    // Threads inherit permissions from the parent channel
                    try {
                        Channel parent = account.channelCache.getChannelByIDInGuild(guildId, channelId);
                        if (parent != null) {
                            if (parent.myPermissions == -1) {
                                Guild guild = account.getGuild(guildId);
                                if (guild != null) {
                                    GuildMember member = account.getMyGuildMember(guild);
                                    parent.myPermissions = parent.computePermissions(
                                        guildId, guild.getBasePermissions(member.roles),
                                        member.roles, account.userId);
                                }
                            }
                            for (int i = 0; i < threads.size(); i++) {
                                ((ChannelThread) threads.elementAt(i)).myPermissions =
                                    parent.myPermissions;
                            }
                        }
                    }
                    catch (Exception e) {
                        Log.w(TAG, "Failed to compute thread permissions for channel " + channelId, e);
                    }

                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            populate(threads);
                        }
                    });
                }
                catch (final DiscordException e) {
                    Log.e(TAG, "Failed to load threads for channel " + channelId, e);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            showProgress(false);
                            showError(e);
                        }
                    });
                }
            }
        }.start();
    }

    private void populate(Vector threads) {
        Vector active = new Vector();
        Vector archived = new Vector();

        for (int i = 0; i < threads.size(); i++) {
            ChannelThread thread = (ChannelThread) threads.elementAt(i);
            if (thread.archived) archived.add(thread);
            else active.add(thread);
        }

        showProgress(false);
        Log.d(TAG, "Populated " + active.size() + " active threads and " + archived.size() + " archived threads");

        rows.clear();
        insert(active, getResources().getString(R.string.active_threads));
        insert(archived, getResources().getString(R.string.archived_threads));

        ((ThreadListAdapter) threadList.getAdapter()).notifyDataSetChanged();
    }

    private void insert(Vector threads, String category) {
        if (category != null && threads.size() > 0) {
            Row header = new Row();
            header.category = true;
            header.name = category;
            rows.add(header);
        }

        for (int i = 0; i < threads.size(); i++) {
            ChannelThread thread = (ChannelThread) threads.elementAt(i);
            Row row = new Row();
            row.thread = thread;
            row.name = thread.getNameForList();
            row.unread = account.unreadManager.hasUnreads(thread);
            row.mentions = account.unreadManager.getMentionCount(thread.id);
            rows.add(row);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        GatewayThread.addListener(this);
        refreshUnreadIndicators();
    }

    @Override
    protected void onPause() {
        GatewayThread.removeListener(this);
        super.onPause();
    }

    private void refreshUnreadIndicators() {
        if (rows == null || account == null) return;

        for (int i = 0; i < rows.size(); i++) {
            Row row = (Row) rows.elementAt(i);
            if (row.category) continue;

            row.unread = account.unreadManager.hasUnreads(row.thread);
            row.mentions = account.unreadManager.getMentionCount(row.thread.id);
        }

        if (threadList != null && threadList.getAdapter() != null) {
            ((ThreadListAdapter) threadList.getAdapter()).notifyDataSetChanged();
        }
    }

    private void showError(final DiscordException e) {
        new AlertDialog.Builder(this).setTitle(e.getTitle()).setMessage(e.getDisplayMessage())
            .setPositiveButton(R.string.action_continue, new DialogInterface.OnClickListener() {
                public void onClick(DialogInterface dialog, int which) {
                    loadThreads(guildId, channelId, true);
                }
            }).setNegativeButton(R.string.action_close, null).show();
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        MenuInflater inflater = getMenuInflater();
        inflater.inflate(R.menu.channel_list, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        switch (item.getItemId()) {
            case R.id.channelRefresh:
                loadThreads(guildId, channelId, true);
                return true;
            default:
                return super.onOptionsItemSelected(item);
        }
    }

    private void showProgress(final boolean show) {
        this.setProgressBarVisibility(show);
        this.setProgressBarIndeterminate(show);
    }

    public void onGatewayConnected() {
    }

    public void onGatewayDisconnected(String reason) {
    }

    public void onGatewayReady(JSONObject data) {
        account.guildMemberCache.activeRequest = false;
    }

    public void onMessageCreate(JSONObject message) {
        Log.d(TAG, "Gateway MESSAGE_CREATE, refreshing unread indicators");
        runOnUiThread(new Runnable() {
            public void run() {
                refreshUnreadIndicators();
            }
        });
    }

    public void onMessageUpdate(JSONObject message) {
    }

    public void onMessageDelete(JSONObject message) {
    }

    public void onMessageAck(JSONObject message) {
        Log.d(TAG, "Gateway MESSAGE_ACK, refreshing unread indicators");
        runOnUiThread(new Runnable() {
            public void run() {
                refreshUnreadIndicators();
            }
        });
    }

    public void onTypingStart(JSONObject data) {
    }

    public void onGuildMembersChunk(JSONObject data) {
        account.guildMemberCache.activeRequest = false;

        if (guildId == 0 || guildRoles == null) return;

        final JSONArray members = data.getArray("members");

        final long gatewayGuildId = Long.parseLong(data.getString("guild_id"));
        if (gatewayGuildId != guildId) return;

        final JSONArray notFound = data.getArray("not_found", new JSONArray());
        Log.d(TAG, "Gateway GUILD_MEMBERS_CHUNK for guild " + gatewayGuildId + ": " +
            members.size() + " members, " + notFound.size() + " not found");

        runOnUiThread(new Runnable() {
            public void run() {
                if (isFinishing()) return;

                for (int i = 0; i < notFound.size(); i++) {
                    long id = Long.parseLong(notFound.getString(i));
                    account.guildMemberCache.set(id + gatewayGuildId, null);
                }

                for (int i = 0; i < members.size(); i++) {
                    JSONObject member = members.getObject(i);
                    long id = Long.parseLong(member.getObject("user").getString("id"));
                    account.guildMemberCache.set(id + gatewayGuildId,
                        new GuildMember(member, guildRoles));
                }

                if (threadList != null && threadList.getAdapter() != null) {
                    ((ThreadListAdapter) threadList.getAdapter()).notifyDataSetChanged();
                }
            }
        });
    }

    public void onPresenceUpdate(JSONObject data) {
    }

    public void onChannelUnread(JSONObject message) {
        Log.d(TAG, "Gateway CHANNEL_UNREAD_UPDATE, refreshing unread indicators");
        runOnUiThread(new Runnable() {
            public void run() {
                refreshUnreadIndicators();
            }
        });
    }

    public void onPassiveUpdateV1(JSONObject data) {
        Log.d(TAG, "Gateway PASSIVE_UPDATE_V1, refreshing unread indicators");
        runOnUiThread(new Runnable() {
            public void run() {
                refreshUnreadIndicators();
            }
        });
    }

    public void onPassiveUpdateV2(JSONObject data) {
        Log.d(TAG, "Gateway PASSIVE_UPDATE_V2, refreshing unread indicators");
        runOnUiThread(new Runnable() {
            public void run() {
                refreshUnreadIndicators();
            }
        });
    }

    private static class Row {
        boolean category;
        boolean unread;
        int mentions;
        String name;
        ChannelThread thread;
    }

    private class ThreadListAdapter extends BaseAdapter {
        private static final int TYPE_CATEGORY = 0;
        private static final int TYPE_CHANNEL = 1;

        private final LayoutInflater inflater;

        public ThreadListAdapter(Context context) {
            inflater = LayoutInflater.from(context);
        }

        public int getCount() {
            return rows.size();
        }

        public Object getItem(int position) {
            return rows.elementAt(position);
        }

        public long getItemId(int position) {
            return position;
        }

        public int getViewTypeCount() {
            return 2;
        }

        public int getItemViewType(int position) {
            return ((Row) rows.elementAt(position)).category ? TYPE_CATEGORY : TYPE_CHANNEL;
        }

        public boolean isEnabled(int position) {
            Row row = (Row) rows.elementAt(position);
            return !row.category;
        }

        public View getView(int position, View convertView, ViewGroup parent) {
            Row row = (Row) rows.elementAt(position);

            if (convertView == null) {
                convertView =
                    inflater.inflate(row.category ? R.layout.category_header : R.layout.thread_row,
                        parent, false);
            }

            if (row.category) {
                TextView text = (TextView) convertView;
                text.setText(row.name);
            }
            else {
                TextView text = (TextView) convertView.findViewById(R.id.threadName);
                TextView description =
                    (TextView) convertView.findViewById(R.id.threadDescription);
                ImageView unreadIndicator =
                    (ImageView) convertView.findViewById(R.id.threadUnread);
                TextView mentionIndicator =
                    (TextView) convertView.findViewById(R.id.threadMentions);

                text.setText(row.name);

                String timestamp = DiscordUtil.formatTimestamp(row.thread.lastMessageID, Settings.use12hTime);
                GuildMember owner = account.guildMemberCache.get(guildId, row.thread.ownerID, threads);
                if (owner != null) {
                    String ownerName = (owner.nickname != null) ? owner.nickname : owner.name;
                    SpannableStringBuilder sb =
                        new SpannableStringBuilder(getResources().getString(R.string.started_by, ownerName));
                    if (Settings.useNameColors && owner.color != 0) {
                        sb.setSpan(new ForegroundColorSpan(owner.color), sb.length() - ownerName.length(),
                            sb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                    sb.setSpan(new StyleSpan(Typeface.BOLD), sb.length() - ownerName.length(),
                        sb.length(), Spannable.SPAN_EXCLUSIVE_EXCLUSIVE);
                    sb.append(" \u00b7 " + timestamp);
                    description.setText(sb);
                } else {
                    description.setText(timestamp);
                }

                unreadIndicator.setVisibility(row.unread ? View.VISIBLE : View.INVISIBLE);

                if (row.mentions > 0) {
                    mentionIndicator.setText(Integer.toString(row.mentions));
                    mentionIndicator.setVisibility(View.VISIBLE);
                }
                else {
                    mentionIndicator.setVisibility(View.GONE);
                }

                if (Settings.lightTheme) {
                    unreadIndicator.setImageResource(R.drawable.unread_indicator_light);
                }
                else {
                    unreadIndicator.setImageResource(R.drawable.unread_indicator);
                }
            }

            return convertView;
        }
    }
}
