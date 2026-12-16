package com.mailssenger.activity;

import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Menu;
import android.view.MenuItem;
import android.widget.EditText;
import android.widget.ListView;
import android.widget.TextView;

import com.mailssenger.R;
import com.mailssenger.contacts.CharacterParser;
import com.mailssenger.contacts.PinyinComparator;
import com.mailssenger.contacts.SideBar;
import com.mailssenger.contacts.SortAdapter;
import com.mailssenger.contacts.UserSortModel;
import com.mailssenger.model.ContactModel;
import com.mailssenger.util.ContactDialog;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * Alphabetical contact list with pinyin initials. Contacts are auto-created
 * from mail headers and can also be added/renamed manually.
 */
public class ContactsActivity extends BaseActivity {

    private ListView sortListView;
    private EditText searchInput;
    private SortAdapter adapter;
    private CharacterParser characterParser;
    private PinyinComparator pinyinComparator;
    private final List<UserSortModel> sourceList = new ArrayList<>();
    private String currentQuery = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.fragment_contacts);
        setupBackNavigation();
        setTitle(R.string.contacts_title);

        sortListView = findViewById(R.id.contacts_listview);
        searchInput = findViewById(R.id.contacts_search_input);
        TextView emptyView = findViewById(R.id.contacts_empty);
        TextView dialog = findViewById(R.id.contacts_dialog);
        SideBar sideBar = findViewById(R.id.contacts_sidebar);

        characterParser = CharacterParser.getInstance();
        pinyinComparator = new PinyinComparator();
        adapter = new SortAdapter(this, new ArrayList<>());
        sortListView.setAdapter(adapter);
        sortListView.setEmptyView(emptyView);
        sideBar.setTextView(dialog);
        sideBar.setOnTouchingLetterChangedListener(letter -> {
            int position = adapter.getPositionForSection(letter.charAt(0));
            if (position != -1) {
                sortListView.setSelection(position);
            }
        });
        sortListView.setOnItemClickListener((parent, view, position, id) -> {
            UserSortModel model = (UserSortModel) adapter.getItem(position);
            if (model != null) {
                ChatActivity.start(this, model.getEmail(), model.getName());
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
                filterData(s.toString());
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!requireLoginOrFinish()) {
            return;
        }
        loadContacts();
    }

    private void loadContacts() {
        sourceList.clear();
        List<ContactModel> contacts = repository.getContacts();
        for (ContactModel contact : contacts) {
            String name = contact.getDisplayName();
            UserSortModel model = new UserSortModel();
            model.setName(name);
            model.setEmail(contact.getEmail());
            String pinyin = characterParser.getSelling(name);
            String sortLetters = "#";
            if (pinyin != null && !pinyin.isEmpty()) {
                char first = Character.toUpperCase(pinyin.charAt(0));
                if (first >= 'A' && first <= 'Z') {
                    sortLetters = String.valueOf(first);
                }
            }
            model.setSortLetters(sortLetters);
            sourceList.add(model);
        }
        Collections.sort(sourceList, pinyinComparator);
        filterData(currentQuery);
    }

    private void filterData(String filter) {
        String query = filter == null ? "" : filter.trim();
        currentQuery = query;
        List<UserSortModel> filtered = new ArrayList<>();
        if (query.isEmpty()) {
            filtered.addAll(sourceList);
        } else {
            String lower = query.toLowerCase(Locale.ROOT);
            for (UserSortModel model : sourceList) {
                String name = model.getName() == null ? "" : model.getName();
                String email = model.getEmail() == null ? "" : model.getEmail();
                String pinyin = characterParser.getSelling(name);
                if (name.toLowerCase(Locale.ROOT).contains(lower)
                        || email.toLowerCase(Locale.ROOT).contains(lower)
                        || (pinyin != null && pinyin.toLowerCase(Locale.ROOT).startsWith(lower))) {
                    filtered.add(model);
                }
            }
        }
        Collections.sort(filtered, pinyinComparator);
        adapter.updateListView(filtered);
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.contacts, menu);
        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        if (item.getItemId() == R.id.action_add_contact) {
            ContactDialog.show(this, repository, this::loadContacts);
            return true;
        }
        return super.onOptionsItemSelected(item);
    }
}
