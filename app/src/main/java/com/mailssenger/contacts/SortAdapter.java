package com.mailssenger.contacts;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.SectionIndexer;
import android.widget.TextView;

import com.mailssenger.R;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Contact list adapter with A-Z section headers and an email subtitle. */
public class SortAdapter extends BaseAdapter implements SectionIndexer {

    private List<UserSortModel> list;
    private final Context context;

    public SortAdapter(Context context, List<UserSortModel> list) {
        this.context = context;
        this.list = list == null ? new ArrayList<>() : list;
    }

    public void updateListView(List<UserSortModel> list) {
        this.list = list == null ? new ArrayList<>() : list;
        notifyDataSetChanged();
    }

    @Override
    public int getCount() {
        return list.size();
    }

    @Override
    public Object getItem(int position) {
        return list.get(position);
    }

    @Override
    public long getItemId(int position) {
        return position;
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        ViewHolder holder;
        if (convertView == null) {
            convertView = LayoutInflater.from(context).inflate(R.layout.contacts_item, parent, false);
            holder = new ViewHolder();
            holder.title = convertView.findViewById(R.id.title);
            holder.subtitle = convertView.findViewById(R.id.subtitle);
            holder.letter = convertView.findViewById(R.id.catalog);
            convertView.setTag(holder);
        } else {
            holder = (ViewHolder) convertView.getTag();
        }
        UserSortModel model = list.get(position);
        int section = getSectionForPosition(position);
        if (position == getPositionForSection(section)) {
            holder.letter.setVisibility(View.VISIBLE);
            holder.letter.setText(model.getSortLetters());
        } else {
            holder.letter.setVisibility(View.GONE);
        }
        holder.title.setText(model.getName());
        if (holder.subtitle != null) {
            holder.subtitle.setText(model.getEmail());
        }
        return convertView;
    }

    @Override
    public int getSectionForPosition(int position) {
        if (position < 0 || position >= list.size()) {
            return 0;
        }
        String letters = list.get(position).getSortLetters();
        return letters == null || letters.isEmpty() ? '#' : letters.charAt(0);
    }

    @Override
    public int getPositionForSection(int section) {
        for (int i = 0; i < getCount(); i++) {
            String sortStr = list.get(i).getSortLetters();
            if (sortStr == null || sortStr.isEmpty()) {
                continue;
            }
            char first = sortStr.toUpperCase(Locale.ROOT).charAt(0);
            if (first == section) {
                return i;
            }
        }
        return -1;
    }

    @Override
    public Object[] getSections() {
        return null;
    }

    private static final class ViewHolder {
        TextView letter;
        TextView title;
        TextView subtitle;
    }
}
