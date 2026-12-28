package fr.alex_app.api.billing;

/**
 * The general terms of use and sale in force (frontend/src/content/conditions-generales.md, page
 * /conditions-generales). A purchase states the version it accepted: a different one is refused, and the accepted
 * version is kept in the order's or the subscription's buyer snapshot. Change the version with the text.
 */
public final class BillingTerms {

    /** The version in force: the frontmatter `version` of conditions-generales.md. */
    public static final String VERSION = "2027-01-01";
    /** The page of the site that publishes them. */
    public static final String PATH = "/conditions-generales";

    private BillingTerms() {
    }
}
