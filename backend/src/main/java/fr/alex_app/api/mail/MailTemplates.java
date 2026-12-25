package fr.alex_app.api.mail;

import java.util.Map;

import org.springframework.web.util.HtmlUtils;

import fr.alex_app.api.mail.Outbox.Template;

/** Subject and bodies of each transactional email, in French and English. `{link}` is the only variable. */
final class MailTemplates {

    record Rendered(String subject, String text, String html) {
    }

    private record Copy(String subject, String intro, String action, String outro) {
    }

    private MailTemplates() {
    }

    static Rendered render(Template template, String locale, Map<String, String> params) {
        Copy copy = "en".equals(locale) ? english(template) : french(template);
        String link = params.get("link");
        StringBuilder text = new StringBuilder(copy.intro()).append("\n\n");
        StringBuilder html = new StringBuilder("<p>").append(HtmlUtils.htmlEscape(copy.intro())).append("</p>");
        if (link != null) {
            text.append(copy.action()).append("en".equals(locale) ? ":\n" : " :\n").append(link).append("\n\n");
            String href = HtmlUtils.htmlEscape(link);
            html.append("<p><a href=\"").append(href).append("\">").append(HtmlUtils.htmlEscape(copy.action()))
                    .append("</a></p><p style=\"color:#666;font-size:13px\">").append(href).append("</p>");
        }
        text.append(copy.outro()).append("\n\n— e-actes.app");
        html.append("<p>").append(HtmlUtils.htmlEscape(copy.outro())).append("</p><p>— e-actes.app</p>");
        return new Rendered(copy.subject(), text.toString(), html.toString());
    }

    private static Copy french(Template template) {
        return switch (template) {
            case VERIFY_EMAIL -> new Copy("Confirmez votre adresse e-mail",
                    "Bienvenue sur e-actes.app. Confirmez votre adresse pour activer votre compte.",
                    "Confirmer mon adresse",
                    "Ce lien est valable 48 heures. Si vous n'avez pas créé de compte, ignorez ce message.");
            case ALREADY_REGISTERED -> new Copy("Vous avez déjà un compte",
                    "Quelqu'un (vous, sans doute) a voulu créer un compte avec cette adresse, qui en a déjà un.",
                    "Mot de passe oublié ?",
                    "Si ce n'était pas vous, ignorez ce message : rien n'a changé sur votre compte.");
            case RESET_PASSWORD -> new Copy("Réinitialisez votre mot de passe",
                    "Vous avez demandé un nouveau mot de passe pour votre compte e-actes.app.",
                    "Choisir un nouveau mot de passe",
                    "Ce lien est valable 1 heure et ne sert qu'une fois. Si vous n'avez rien demandé, ignorez ce message.");
            case PASSWORD_CHANGED -> new Copy("Votre mot de passe a été modifié",
                    "Le mot de passe de votre compte e-actes.app vient d'être modifié. Vos autres sessions et "
                            + "applications connectées ont été déconnectées.",
                    "Mot de passe oublié ?",
                    "Si vous n'êtes pas à l'origine de ce changement, réinitialisez votre mot de passe tout de suite.");
            case CONFIRM_DELETION -> new Copy("Confirmez la suppression de votre compte",
                    "Vous avez demandé la suppression de votre compte e-actes.app. Rien n'est supprimé tant que "
                            + "vous n'avez pas confirmé.",
                    "Supprimer définitivement mon compte",
                    "Ce lien est valable 30 minutes et ne sert qu'une fois. Votre sauvegarde chiffrée sera effacée aussitôt, "
                            + "sans délai de grâce. Si vous n'avez rien demandé, changez votre mot de passe.");
            case ACCOUNT_DELETED -> new Copy("Votre compte a été supprimé",
                    "Votre compte e-actes.app et ses données ont été supprimés, sauvegarde chiffrée comprise.", "",
                    "Merci d'avoir utilisé e-actes.app.");
            case DEVICE_REVOKED -> new Copy("Un appareil a été retiré de votre sauvegarde",
                    "Un appareil vient d'être retiré de votre compte e-actes.app : il n'a plus accès à la sauvegarde "
                            + "chiffrée, et les clés seront renouvelées par l'un de vos autres postes dès qu'il sera "
                            + "allumé. Les fichiers déjà présents sur l'appareil retiré ne sont protégés que par le "
                            + "chiffrement de son disque.",
                    "Voir mes appareils",
                    "Si vous n'êtes pas à l'origine de ce retrait, changez votre mot de passe tout de suite.");
            case BACKUP_QUOTA_80 -> new Copy("Votre sauvegarde atteint 80 % de son volume",
                    "La sauvegarde chiffrée de votre compte e-actes.app occupe 80 % du volume de votre offre. Les "
                            + "contenus supprimés ou remplacés sont libérés après 30 jours.",
                    "Voir ma sauvegarde",
                    "Quand le volume sera plein, les envois s'arrêteront (rien n'est perdu sur vos postes).");
            case BACKUP_QUOTA_FULL -> new Copy("Votre sauvegarde est pleine",
                    "La sauvegarde chiffrée de votre compte e-actes.app a atteint le volume de votre offre : les "
                            + "envois sont arrêtés. Vos fichiers restent sur vos postes et partiront dès qu'il y aura de la place.",
                    "Voir ma sauvegarde",
                    "Changez d'offre, ou supprimez des fichiers : l'espace est libéré 30 jours après.");
            case BACKUP_DEVICE_LATE -> new Copy("Un poste ne se synchronise plus",
                    "L'un de vos postes n'a rien reçu de la sauvegarde depuis plus de 30 jours.",
                    "Voir mes appareils",
                    "S'il n'est plus utilisé, retirez-le de votre compte ; sinon, ouvrez Obsidian sur ce poste.");
            case BACKUP_QUARANTINE -> new Copy("Suppression massive mise de côté dans votre sauvegarde",
                    "Un poste vient de supprimer ou de remplacer une grande partie de votre coffre. Par précaution, "
                            + "rien n'a été effacé de la sauvegarde.",
                    "Confirmer ou rétablir",
                    "Si ce n'était pas voulu (fausse manipulation, logiciel malveillant), rétablissez l'état d'avant.");
            case BACKUP_ROLLBACK -> new Copy("Anomalie détectée sur votre sauvegarde",
                    "L'un de vos postes a constaté que la sauvegarde était revenue à un état plus ancien que celui "
                            + "qu'il connaissait. Il s'est arrêté sans rien appliquer.",
                    "Voir ma sauvegarde",
                    "Dans Obsidian, choisissez de republier l'état de ce poste ou d'accepter celui de la sauvegarde.");
            case BACKUP_VAULT_REPLACED -> new Copy("Votre sauvegarde a été remplacée",
                    "La sauvegarde chiffrée de votre compte e-actes.app vient d'être remplacée par le coffre d'un de "
                            + "vos postes. Les autres postes doivent la rejoindre à nouveau.",
                    "Voir ma sauvegarde",
                    "Si vous n'êtes pas à l'origine de ce remplacement, changez votre mot de passe tout de suite.");
            case BACKUP_MASS_DELETE -> new Copy("Suppression massive confirmée sur un poste",
                    "Sur l'un de vos postes, la suppression d'un grand nombre de fichiers a été confirmée et envoyée "
                            + "à la sauvegarde.",
                    "Voir ma sauvegarde",
                    "Les contenus restent récupérables 30 jours. Si ce n'était pas voulu, ouvrez votre compte.");
            case OPS_DB_BACKUP_MISSING -> new Copy("Exploitation : sauvegarde de la base manquante",
                    "Aucune sauvegarde de la base n'a été faite aujourd'hui (tâche eactes-db-backup, 3 h).", "",
                    "Voir journalctl -u eactes-db-backup.service sur l'hôte, puis DEPLOY.md, « Database backup ».");
        };
    }

    private static Copy english(Template template) {
        return switch (template) {
            case VERIFY_EMAIL -> new Copy("Confirm your email address",
                    "Welcome to e-actes.app. Confirm your address to activate your account.",
                    "Confirm my address",
                    "This link is valid for 48 hours. If you did not create an account, ignore this message.");
            case ALREADY_REGISTERED -> new Copy("You already have an account",
                    "Someone (probably you) tried to create an account with this address, which already has one.",
                    "Forgot your password?",
                    "If it was not you, ignore this message: nothing changed on your account.");
            case RESET_PASSWORD -> new Copy("Reset your password",
                    "You asked for a new password for your e-actes.app account.",
                    "Choose a new password",
                    "This link is valid for 1 hour and works once. If you did not ask, ignore this message.");
            case PASSWORD_CHANGED -> new Copy("Your password was changed",
                    "The password of your e-actes.app account was just changed. Your other sessions and connected "
                            + "apps were signed out.",
                    "Forgot your password?",
                    "If you did not make this change, reset your password right away.");
            case CONFIRM_DELETION -> new Copy("Confirm the deletion of your account",
                    "You asked to delete your e-actes.app account. Nothing is deleted until you confirm.",
                    "Delete my account for good",
                    "This link is valid for 30 minutes and works once. Your encrypted backup will be erased at once, with "
                            + "no grace period. If you did not ask, change your password.");
            case ACCOUNT_DELETED -> new Copy("Your account was deleted",
                    "Your e-actes.app account and its data were deleted.", "",
                    "Thank you for using e-actes.app.");
            case DEVICE_REVOKED -> new Copy("A device was removed from your backup",
                    "A device was just removed from your e-actes.app account: it no longer has access to the "
                            + "encrypted backup, and the keys will be renewed by one of your other computers as soon as "
                            + "it is on. Files already on the removed device are only protected by its disk encryption.",
                    "See my devices",
                    "If you did not remove it, change your password right away.");
            case BACKUP_QUOTA_80 -> new Copy("Your backup reaches 80 % of its volume",
                    "The encrypted backup of your e-actes.app account uses 80 % of your plan's volume. Deleted or "
                            + "replaced contents are freed after 30 days.",
                    "See my backup",
                    "Once the volume is full, uploads stop (nothing is lost on your computers).");
            case BACKUP_QUOTA_FULL -> new Copy("Your backup is full",
                    "The encrypted backup of your e-actes.app account reached your plan's volume: uploads are stopped. "
                            + "Your files stay on your computers and will be sent once there is room.",
                    "See my backup",
                    "Change plan, or delete files: the space is freed 30 days later.");
            case BACKUP_DEVICE_LATE -> new Copy("A computer no longer syncs",
                    "One of your computers has not received anything from the backup for more than 30 days.",
                    "See my devices",
                    "If it is no longer used, remove it from your account; otherwise, open Obsidian on it.");
            case BACKUP_QUARANTINE -> new Copy("Mass deletion set aside in your backup",
                    "A computer just deleted or replaced a large part of your vault. As a precaution, nothing was "
                            + "erased from the backup.",
                    "Confirm or restore",
                    "If it was not intended (mistake, malware), restore the previous state.");
            case BACKUP_ROLLBACK -> new Copy("Anomaly detected on your backup",
                    "One of your computers found the backup back to an older state than the one it knew. It stopped "
                            + "without applying anything.",
                    "See my backup",
                    "In Obsidian, choose to republish this computer's state or to accept the backup's.");
            case BACKUP_VAULT_REPLACED -> new Copy("Your backup was replaced",
                    "The encrypted backup of your e-actes.app account was just replaced by the vault of one of your "
                            + "computers. The other computers must join it again.",
                    "See my backup",
                    "If you did not replace it, change your password right away.");
            case BACKUP_MASS_DELETE -> new Copy("Mass deletion confirmed on a computer",
                    "On one of your computers, the deletion of many files was confirmed and sent to the backup.",
                    "See my backup",
                    "Contents stay recoverable for 30 days. If it was not intended, open your account.");
            case OPS_DB_BACKUP_MISSING -> new Copy("Operations: database backup missing",
                    "No database backup was made today (eactes-db-backup job, 3:00).", "",
                    "See journalctl -u eactes-db-backup.service on the host, then DEPLOY.md, \"Database backup\".");
        };
    }
}
