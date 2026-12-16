package com.mailssenger.model;

/**
 * A person the user has exchanged mail with, or added manually. Email address
 * (lower-cased) is the primary key; the name is only a display label.
 */
public class ContactModel {
    private String email = "";
    private String name = "";
    /** True when the user explicitly added or renamed the contact. */
    private boolean manual = false;

    public ContactModel() {
    }

    public ContactModel(String email, String name, boolean manual) {
        this.email = email;
        this.name = name;
        this.manual = manual;
    }

    public String getEmail() {
        return email == null ? "" : email;
    }

    public void setEmail(String email) {
        this.email = email;
    }

    public String getName() {
        return name == null ? "" : name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public boolean isManual() {
        return manual;
    }

    public void setManual(boolean manual) {
        this.manual = manual;
    }

    public String getDisplayName() {
        String n = getName().trim();
        return n.isEmpty() ? getEmail() : n;
    }
}
