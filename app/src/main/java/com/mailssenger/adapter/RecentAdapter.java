package com.mailssenger.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.mailssenger.R;
import com.mailssenger.activity.ChatActivity;
import com.mailssenger.model.Conversation;
import com.mailssenger.util.AvatarUtil;
import com.mailssenger.util.TimeUtil;

import java.util.ArrayList;
import java.util.List;

/** Conversation rows derived from cached mail (one row per contact). */
public class RecentAdapter extends BaseAdapter {

    private final Context context;
    private final LayoutInflater inflater;
    private List<Conversation> data = new ArrayList<>();

    public RecentAdapter(Context context) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
    }

    public void setData(List<Conversation> data) {
        this.data = data == null ? new ArrayList<>() : data;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return data.size();
    }

    @Override
    public Object getItem(int position) {
        return data.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(R.layout.recent_listview_item, parent, false);
            holder = new ViewHolder();
            holder.image = convertView.findViewById(R.id.recent_list_item_img);
            holder.name = convertView.findViewById(R.id.recent_list_item_name);
            holder.time = convertView.findViewById(R.id.recent_list_item_time);
            holder.message = convertView.findViewById(R.id.recent_list_item_msg);
            holder.tips = convertView.findViewById(R.id.recent_list_item_tips);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        final Conversation item = data.get(position);
        final String displayName = item.getDisplayName();
        holder.name.setText(displayName);
        holder.time.setText(TimeUtil.conversationTime(context, item.getLastTime()));

        String snippet = item.getSnippet();
        if (snippet == null || snippet.trim().isEmpty()) {
            snippet = item.getLastSubject();
        }
        String display = item.isLastOutgoing()
                ? context.getString(R.string.conversation_you_format, snippet) : snippet;
        holder.message.setText(display);
        holder.image.setImageResource(AvatarUtil.avatarFor(item.getPeerEmail()));

        if (item.getUnreadCount() > 0) {
            holder.tips.setVisibility(View.VISIBLE);
            holder.tips.setText(item.getUnreadCount() > 99 ? "99+" : String.valueOf(item.getUnreadCount()));
        } else {
            holder.tips.setVisibility(View.GONE);
        }

        convertView.setOnClickListener(v -> ChatActivity.start(context,
                item.getPeerEmail(), displayName));
        return convertView;
    }

    private static final class ViewHolder {
        ImageView image;
        TextView name;
        TextView time;
        TextView message;
        TextView tips;
    }
}
