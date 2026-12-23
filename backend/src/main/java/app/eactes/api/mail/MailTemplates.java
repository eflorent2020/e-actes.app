package app.eactes.api.mail;

import java.util.Map;

import org.springframework.web.util.HtmlUtils;

import app.eactes.api.mail.Outbox.Template;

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
                    "Ce lien est valable 1 heure. Si vous n'avez rien demandé, changez votre mot de passe.");
            case ACCOUNT_DELETED -> new Copy("Votre compte a été supprimé",
                    "Votre compte e-actes.app et ses données ont été supprimés.", "",
                    "Merci d'avoir utilisé e-actes.app.");
            case DEVICE_REVOKED -> new Copy("Un appareil a été retiré de votre sauvegarde",
                    "Un appareil vient d'être retiré de votre compte e-actes.app : il n'a plus accès à la sauvegarde "
                            + "chiffrée, et les clés seront renouvelées par l'un de vos autres postes dès qu'il sera "
                            + "allumé. Les fichiers déjà présents sur l'appareil retiré ne sont protégés que par le "
                            + "chiffrement de son disque.",
                    "Voir mes appareils",
                    "Si vous n'êtes pas à l'origine de ce retrait, changez votre mot de passe tout de suite.");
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
                    "This link is valid for 1 hour. If you did not ask, change your password.");
            case ACCOUNT_DELETED -> new Copy("Your account was deleted",
                    "Your e-actes.app account and its data were deleted.", "",
                    "Thank you for using e-actes.app.");
            case DEVICE_REVOKED -> new Copy("A device was removed from your backup",
                    "A device was just removed from your e-actes.app account: it no longer has access to the "
                            + "encrypted backup, and the keys will be renewed by one of your other computers as soon as "
                            + "it is on. Files already on the removed device are only protected by its disk encryption.",
                    "See my devices",
                    "If you did not remove it, change your password right away.");
        };
    }
}
