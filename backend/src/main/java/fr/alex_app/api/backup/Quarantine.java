package fr.alex_app.api.backup;

/**
 * When a destruction is massive enough to be quarantined (plugin's BACKUP-SPEC.md §7.6): more than 200 entries
 * deleted or replaced within an hour, or more than 10 % of a vault of at least 20 files. What a compromised device
 * cannot get around: the server keeps the replaced contents until the lawyer confirms on the site.
 */
final class Quarantine {

    static final int MAX_ENTRIES = 200;

    private Quarantine() {
    }

    /** @param batch destroyed by this commit; recent: by the commits of the last hour; live: files before it */
    static boolean applies(int batch, int recent, int live) {
        int total = batch + recent;
        return batch > 0 && (total > MAX_ENTRIES || (live >= 20 && total * 10L > live));
    }
}
