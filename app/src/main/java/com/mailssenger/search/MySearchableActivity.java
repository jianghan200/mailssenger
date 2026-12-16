package com.mailssenger.search;

import android.app.SearchManager;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.KeyEvent;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import com.mailssenger.R;
import com.mailssenger.activity.BaseActivity;
import com.mailssenger.activity.ChatActivity;
import com.mailssenger.activity.MailContentActivity;
import com.mailssenger.model.ContactModel;
import com.mailssenger.model.MailModel;

import java.util.ArrayList;
import java.util.List;

/**
 * Local search across cached mail and contacts. The old screen only filtered
 * contacts with a hidden SearchView; this one has a visible query field and
 * shows both kinds of result.
 */
public class MySearchableActivity extends BaseActivity {

    private static final int TYPE_CONTACT = 0;
    private static final int TYPE_MAIL = 1;

    private EditText searchInput;
    private TextView statusView;
    private SearchAdapter adapter;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private Runnable pendingSearch;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);
        setupBackNavigation();
        setTitle(R.string.search_screen_title);

        searchInput = findViewById(R.id.search_input);
        statusView = findViewById(R.id.search_status);
        ListView listView = findViewById(R.id.search_list);
        adapter = new SearchAdapter();
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((parent, view, position, id) -> {
            SearchResult result = adapter.getItem(position);
            if (result == null) {
                return;
            }
            if (result.type == TYPE_CONTACT) {
                ChatActivity.start(this, result.id, result.title);
            } else {
                MailContentActivity.start(this, result.id);
            }
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                scheduleSearch(s.toString());
            }
        });
        searchInput.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_SEARCH
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER)) {
                runSearch(searchInput.getText().toString());
                hideKeyboard();
                return true;
            }
            return false;
        });

        String initial = null;
        if (Intent.ACTION_SEARCH.equals(getIntent().getAction())) {
            initial = getIntent().getStringExtra(SearchManager.QUERY);
        }
        if (initial != null && !initial.trim().isEmpty()) {
            searchInput.setText(initial);
            searchInput.setSelection(searchInput.getText().length());
        } else {
            showEmptyHint();
        }
    }

    private void scheduleSearch(final String query) {
        if (pendingSearch != null) {
            handler.removeCallbacks(pendingSearch);
        }
        pendingSearch = () -> runSearch(query);
        handler.postDelayed(pendingSearch, 220L);
    }

    private void runSearch(String rawQuery) {
        if (isFinishing()) {
            return;
        }
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (query.isEmpty()) {
            adapter.setResults(new ArrayList<>());
            showEmptyHint();
            return;
        }
        List<SearchResult> results = new ArrayList<>();
        for (ContactModel contact : repository.searchContacts(query)) {
            SearchResult result = new SearchResult();
            result.type = TYPE_CONTACT;
            result.id = contact.getEmail();
            result.title = contact.getDisplayName();
            result.subtitle = getString(R.string.search_result_contact, contact.getEmail());
            results.add(result);
        }
        for (MailModel mail : repository.searchMails(query)) {
            SearchResult result = new SearchResult();
            result.type = TYPE_MAIL;
            result.id = mail.getId();
            String subject = mail.getSubject().trim();
            result.title = subject.isEmpty() ? getString(R.string.mail_no_subject) : subject;
            String peer = mail.getPeerName().trim();
            if (peer.isEmpty()) {
                peer = mail.getPeerEmail();
            }
            if (peer.isEmpty()) {
                peer = mail.isOutgoing() ? mail.getToWho() : mail.getFromWho();
            }
            result.subtitle = mail.isOutgoing()
                    ? getString(R.string.search_result_mail_to, peer)
                    : getString(R.string.search_result_mail_from, peer);
            results.add(result);
        }
        adapter.setResults(results);
        if (results.isEmpty()) {
            statusView.setText(getString(R.string.search_status_no_results, query));
        } else {
            statusView.setText(getString(R.string.search_status_results, results.size()));
        }
    }

    private void showEmptyHint() {
        statusView.setText(R.string.search_status_empty);
    }

    private void hideKeyboard() {
        InputMethodManager imm = (InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
        if (imm != null) {
            imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private final class SearchAdapter extends BaseAdapter {
        private List<SearchResult> results = new ArrayList<>();

        void setResults(List<SearchResult> results) {
            this.results = results == null ? new ArrayList<>() : results;
            notifyDataSetChanged();
        }

        @Override
        public int getCount() {
            return results.size();
        }

        @Override
        public SearchResult getItem(int position) {
            return results.get(position);
        }

        @Override
        public long getItemId(int position) {
            return position;
        }

        @Override
        public View getView(int position, View convertView, ViewGroup parent) {
            ViewHolder holder;
            if (convertView == null) {
                convertView = LayoutInflater.from(MySearchableActivity.this)
                        .inflate(R.layout.search_result_item, parent, false);
                holder = new ViewHolder();
                holder.title = convertView.findViewById(R.id.search_item_title);
                holder.subtitle = convertView.findViewById(R.id.search_item_subtitle);
                convertView.setTag(holder);
            } else {
                holder = (ViewHolder) convertView.getTag();
            }
            SearchResult result = results.get(position);
            holder.title.setText(result.title);
            holder.subtitle.setText(result.subtitle);
            return convertView;
        }
    }

    private static final class ViewHolder {
        TextView title;
        TextView subtitle;
    }

    private static final class SearchResult {
        int type;
        String id;
        String title;
        String subtitle;
    }
}
