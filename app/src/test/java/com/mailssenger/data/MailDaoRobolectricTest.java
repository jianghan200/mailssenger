package com.mailssenger.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;

import com.mailssenger.model.MailModel;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.util.List;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 28, application = android.app.Application.class)
public class MailDaoRobolectricTest {

    private Context context;
    private DbHelper helper;
    private MailDao mailDao;

    @Before
    public void setUp() {
        context = RuntimeEnvironment.getApplication();
        context.deleteDatabase(DbHelper.DB_NAME);
        helper = new DbHelper(context);
        mailDao = new MailDao(context, helper);
    }

    @After
    public void tearDown() {
        helper.close();
        context.deleteDatabase(DbHelper.DB_NAME);
    }

    private static MailModel mail(String id, String subject, long time) {
        MailModel model = new MailModel();
        model.setId(id);
        model.setMessageId(id);
        model.setAccount("alice@example.com");
        model.setFolder("INBOX");
        model.setUid(7);
        model.setUidValidity(99);
        model.setSubject(subject);
        model.setContent("Hello body");
        model.setFromWho("Bob <bob@example.com>");
        model.setPeerEmail("bob@example.com");
        model.setPeerName("Bob");
        model.setTime(time);
        model.setSeen(false);
        model.setServerSaved(true);
        return model;
    }

    @Test
    public void newColumnsRoundTripThroughSqlite() {
        mailDao.save(mail("<a@example.com>", "Project notes", 1000L));
        MailModel loaded = mailDao.findById("<a@example.com>");
        assertNotNull(loaded);
        assertEquals(99, loaded.getUidValidity());
        assertEquals(7, loaded.getUid());
        assertTrue(loaded.isServerSaved());
        assertEquals("Bob <bob@example.com>", loaded.getFromWho());
        assertTrue(loaded.getReplyTo().isEmpty());
    }

    @Test
    public void folderValidityAndTombstonesPersist() {
        assertEquals(0, mailDao.getFolderUidValidity("alice@example.com", "INBOX"));
        mailDao.saveFolderUidValidity("alice@example.com", "INBOX", 123L);
        assertEquals(123L, mailDao.getFolderUidValidity("Alice@Example.com", "INBOX"));

        mailDao.save(mail("<a@example.com>", "One", 1000L));
        mailDao.invalidateFolderUids("alice@example.com", "INBOX");
        MailModel invalidated = mailDao.findById("<a@example.com>");
        assertEquals(-1, invalidated.getUid());
        assertEquals(0, invalidated.getUidValidity());

        assertFalse(mailDao.isTombstoned("<gone@example.com>"));
        mailDao.addTombstone("<gone@example.com>");
        assertTrue(mailDao.isTombstoned("<gone@example.com>"));
        mailDao.clearTombstones();
        assertFalse(mailDao.isTombstoned("<gone@example.com>"));
    }

    @Test
    public void searchAndThreadQueriesWork() {
        mailDao.save(mail("<a@example.com>", "Project notes", 2000L));
        MailModel second = mail("<b@example.com>", "Lunch", 3000L);
        second.setContent("Meet at noon");
        second.setSeen(true);
        mailDao.save(second);

        assertEquals(2, mailDao.listRecent(10).size());
        assertEquals("<b@example.com>", mailDao.listRecent(1).get(0).getId());
        List<MailModel> found = mailDao.search("project", 10);
        assertEquals(1, found.size());
        assertEquals("<a@example.com>", found.get(0).getId());
        assertTrue(mailDao.search("100% weird", 10).isEmpty());
        assertEquals(2, mailDao.listByPeer("bob@example.com").size());
        assertTrue(mailDao.listByPeer("nobody@example.com").isEmpty());
        assertNull(mailDao.findById("missing"));
    }
}
