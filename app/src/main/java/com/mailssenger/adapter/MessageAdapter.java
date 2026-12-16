package com.mailssenger.adapter;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;

import com.mailssenger.CommonApplication;
import com.mailssenger.R;
import com.mailssenger.activity.MailContentActivity;
import com.mailssenger.activity.UserInfoActivity;
import com.mailssenger.core.Prefs;
import com.mailssenger.model.MailModel;
import com.mailssenger.util.AvatarUtil;
import com.mailssenger.util.TextUtil;
import com.mailssenger.util.TimeUtil;

import java.util.ArrayList;
import java.util.List;

/**
 * Chat bubbles backed directly by emails. Incoming mail is on the left, mail
 * sent by this account is on the right; tapping a bubble opens the full mail.
 */
public class MessageAdapter extends BaseAdapter {

    private static final long TIME_GAP_MS = 5 * 60 * 1000L;

    private final Context context;
    private final LayoutInflater inflater;
    private final String peerEmail;
    private final String selfEmail;
    private final Prefs prefs;
    private List<MailModel> mails;

    public MessageAdapter(Context context, List<MailModel> mails, String peerEmail) {
        this.context = context;
        this.inflater = LayoutInflater.from(context);
        this.peerEmail = peerEmail;
        this.mails = mails == null ? new ArrayList<>() : mails;
        this.selfEmail = CommonApplication.getInstance().getRepository().getAccountEmail();
        this.prefs = new Prefs(context);
    }

    public void setMails(List<MailModel> mails) {
        this.mails = mails == null ? new ArrayList<>() : mails;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return mails.size();
    }

    @Override
    public Object getItem(int position) {
        return mails.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public int getViewTypeCount() {
        return 2;
    }

    @Override
    public int getItemViewType(int position) {
        return mails.get(position).isOutgoing() ? 1 : 0;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        final MailModel mail = mails.get(position);
        final boolean outgoing = mail.isOutgoing();
        ViewHolder holder;
        if (convertView == null) {
            convertView = inflater.inflate(
                    outgoing ? R.layout.chat_item_right_mail : R.layout.chat_item_left_mail,
                    parent, false);
            holder = new ViewHolder();
            holder.datetime = convertView.findViewById(R.id.datetime);
            holder.icon = convertView.findViewById(R.id.icon);
            holder.body = convertView.findViewById(R.id.message_body);
            holder.title = convertView.findViewById(R.id.message_title);
            holder.content = convertView.findViewById(R.id.message_content);
            holder.attachment = convertView.findViewById(R.id.message_attachment);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }

        boolean showTime = position == 0;
        if (!showTime) {
            long previous = mails.get(position - 1).getTime();
            showTime = mail.getTime() - previous > TIME_GAP_MS || mail.getTime() < previous;
        }
        holder.datetime.setVisibility(showTime ? View.VISIBLE : View.GONE);
        if (showTime) {
            holder.datetime.setText(TimeUtil.chatTime(context, mail.getTime()));
        }

        if (outgoing && !prefs.isShowAvatars()) {
            holder.icon.setVisibility(View.GONE);
            holder.icon.setOnClickListener(null);
        } else {
            holder.icon.setVisibility(View.VISIBLE);
            String avatarEmail = outgoing ? selfEmail
                    : (!mail.getPeerEmail().isEmpty() ? mail.getPeerEmail() : peerEmail);
            holder.icon.setImageResource(AvatarUtil.avatarFor(avatarEmail));
            if (!outgoing) {
                final String targetEmail = avatarEmail;
                holder.icon.setOnClickListener(v -> UserInfoActivity.start(context, targetEmail));
            } else {
                holder.icon.setOnClickListener(null);
            }
        }

        String subject = mail.getSubject().trim();
        if (subject.isEmpty()) {
            holder.title.setVisibility(View.GONE);
        } else {
            holder.title.setVisibility(View.VISIBLE);
            holder.title.setText(subject);
        }

        String preview = TextUtil.preview(mail, 240);
        if (preview.isEmpty()) {
            if (subject.isEmpty()) {
                holder.content.setVisibility(View.VISIBLE);
                holder.content.setText(R.string.mail_no_content);
            } else {
                holder.content.setVisibility(View.GONE);
            }
        } else {
            holder.content.setVisibility(View.VISIBLE);
            holder.content.setText(preview);
        }

        int attachmentCount = mail.getAttachments().size();
        if (attachmentCount > 0) {
            holder.attachment.setVisibility(View.VISIBLE);
            holder.attachment.setText(context.getString(R.string.bubble_attachments, attachmentCount));
        } else {
            holder.attachment.setVisibility(View.GONE);
        }

        holder.body.setOnClickListener(v -> MailContentActivity.start(context, mail.getId()));
        return convertView;
    }

    private static final class ViewHolder {
        TextView datetime;
        ImageView icon;
        View body;
        TextView title;
        TextView content;
        TextView attachment;
    }
}
