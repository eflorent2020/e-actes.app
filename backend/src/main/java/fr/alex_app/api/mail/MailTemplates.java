package fr.alex_app.api.mail;

import java.util.Map;

import org.springframework.web.util.HtmlUtils;

import fr.alex_app.api.mail.Outbox.Template;

/**
 * Subject and bodies of each transactional email, in French and English. `link` becomes the button; any other
 * parameter replaces its `{name}` in the texts (escaped in the HTML part).
 */
final class MailTemplates {

    record Rendered(String subject, String text, String html) {
    }

    private record Copy(String subject, String intro, String action, String outro) {
    }

    private MailTemplates() {
    }

    static Rendered render(Template template, String locale, Map<String, String> params) {
        Copy copy = fill("en".equals(locale) ? english(template) : french(template), params);
        String link = params.get("link");
        StringBuilder text = new StringBuilder();
        StringBuilder html = new StringBuilder();
        if (params.containsKey("testMode")) {
            // a purchase of the test channel (billing testers): nothing real was paid
            String notice = "en".equals(locale) ? "Test operation: no real payment, no real invoice."
                    : "Opération de test : aucun paiement réel, aucune facture réelle.";
            copy = new Copy("[TEST] " + copy.subject(), copy.intro(), copy.action(), copy.outro());
            text.append(notice).append("\n\n");
            html.append("<p style=\"color:#a15c00;font-weight:bold\">").append(HtmlUtils.htmlEscape(notice)).append("</p>");
        }
        text.append(copy.intro()).append("\n\n");
        html.append("<p>").append(HtmlUtils.htmlEscape(copy.intro())).append("</p>");
        if (link != null) {
            text.append(copy.action()).append("en".equals(locale) ? ":\n" : " :\n").append(link).append("\n\n");
            String href = HtmlUtils.htmlEscape(link);
            html.append("<p><a href=\"").append(href).append("\">").append(HtmlUtils.htmlEscape(copy.action()))
                    .append("</a></p><p style=\"color:#666;font-size:13px\">").append(href).append("</p>");
        }
        text.append(copy.outro()).append("\n\n");
        html.append("<p>").append(HtmlUtils.htmlEscape(copy.outro())).append("</p>");
        String terms = params.get("termsUrl");
        if (terms != null) {
            // the terms accepted with the purchase, on a durable medium: the email keeps their version and address
            String line = "en".equals(locale)
                    ? "General terms of use and sale accepted (version of " + params.get("termsVersion") + "):"
                    : "Conditions générales d'utilisation et de vente acceptées (version du " + params.get("termsVersion")
                            + ") :";
            text.append(line).append("\n").append(terms).append("\n\n");
            String href = HtmlUtils.htmlEscape(terms);
            html.append("<p style=\"color:#666;font-size:13px\">").append(HtmlUtils.htmlEscape(line))
                    .append(" <a href=\"").append(href).append("\">").append(href).append("</a></p>");
        }
        text.append("— alex-app.fr");
        html.append("<p>— alex-app.fr</p>");
        return new Rendered(copy.subject(), text.toString(), html.toString());
    }

    private static Copy fill(Copy copy, Map<String, String> params) {
        String subject = copy.subject();
        String intro = copy.intro();
        String outro = copy.outro();
        for (Map.Entry<String, String> p : params.entrySet()) {
            if (!"link".equals(p.getKey())) {
                String token = "{" + p.getKey() + "}";
                subject = subject.replace(token, p.getValue());
                intro = intro.replace(token, p.getValue());
                outro = outro.replace(token, p.getValue());
            }
        }
        return new Copy(subject, intro, copy.action(), outro);
    }

    private static Copy french(Template template) {
        return switch (template) {
            case VERIFY_EMAIL -> new Copy("Confirmez votre adresse e-mail",
                    "Bienvenue sur alex-app.fr. Confirmez votre adresse pour activer votre compte.",
                    "Confirmer mon adresse",
                    "Ce lien est valable 48 heures. Si vous n'avez pas créé de compte, ignorez ce message.");
            case ALREADY_REGISTERED -> new Copy("Vous avez déjà un compte",
                    "Quelqu'un (vous, sans doute) a voulu créer un compte avec cette adresse, qui en a déjà un.",
                    "Mot de passe oublié ?",
                    "Si ce n'était pas vous, ignorez ce message : rien n'a changé sur votre compte.");
            case RESET_PASSWORD -> new Copy("Réinitialisez votre mot de passe",
                    "Vous avez demandé un nouveau mot de passe pour votre compte alex-app.fr.",
                    "Choisir un nouveau mot de passe",
                    "Ce lien est valable 1 heure et ne sert qu'une fois. Si vous n'avez rien demandé, ignorez ce message.");
            case PASSWORD_CHANGED -> new Copy("Votre mot de passe a été modifié",
                    "Le mot de passe de votre compte alex-app.fr vient d'être modifié. Vos autres sessions et "
                            + "applications connectées ont été déconnectées.",
                    "Mot de passe oublié ?",
                    "Si vous n'êtes pas à l'origine de ce changement, réinitialisez votre mot de passe tout de suite.");
            case CONFIRM_DELETION -> new Copy("Confirmez la suppression de votre compte",
                    "Vous avez demandé la suppression de votre compte alex-app.fr. Rien n'est supprimé tant que "
                            + "vous n'avez pas confirmé.",
                    "Supprimer définitivement mon compte",
                    "Ce lien est valable 30 minutes et ne sert qu'une fois. Votre sauvegarde chiffrée sera effacée aussitôt, "
                            + "sans délai de grâce. Si vous n'avez rien demandé, changez votre mot de passe.");
            case ACCOUNT_DELETED -> new Copy("Votre compte a été supprimé",
                    "Votre compte alex-app.fr et ses données ont été supprimés, sauvegarde chiffrée comprise.", "",
                    "Merci d'avoir utilisé alex-app.fr.");
            case DEVICE_REVOKED -> new Copy("Un appareil a été retiré de votre sauvegarde",
                    "Un appareil vient d'être retiré de votre compte alex-app.fr : il n'a plus accès à la sauvegarde "
                            + "chiffrée, et les clés seront renouvelées par l'un de vos autres postes dès qu'il sera "
                            + "allumé. Les fichiers déjà présents sur l'appareil retiré ne sont protégés que par le "
                            + "chiffrement de son disque.",
                    "Voir mes appareils",
                    "Si vous n'êtes pas à l'origine de ce retrait, changez votre mot de passe tout de suite.");
            case BACKUP_QUOTA_80 -> new Copy("Votre sauvegarde atteint 80 % de son volume",
                    "La sauvegarde chiffrée de votre compte alex-app.fr occupe 80 % du volume de votre offre. Les "
                            + "contenus supprimés ou remplacés sont libérés après 30 jours.",
                    "Voir ma sauvegarde",
                    "Quand le volume sera plein, les envois s'arrêteront (rien n'est perdu sur vos postes).");
            case BACKUP_QUOTA_FULL -> new Copy("Votre sauvegarde est pleine",
                    "La sauvegarde chiffrée de votre compte alex-app.fr a atteint le volume de votre offre : les "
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
                    "La sauvegarde chiffrée de votre compte alex-app.fr vient d'être remplacée par le coffre d'un de "
                            + "vos postes. Les autres postes doivent la rejoindre à nouveau.",
                    "Voir ma sauvegarde",
                    "Si vous n'êtes pas à l'origine de ce remplacement, changez votre mot de passe tout de suite.");
            case BACKUP_MASS_DELETE -> new Copy("Suppression massive confirmée sur un poste",
                    "Sur l'un de vos postes, la suppression d'un grand nombre de fichiers a été confirmée et envoyée "
                            + "à la sauvegarde.",
                    "Voir ma sauvegarde",
                    "Les contenus restent récupérables 30 jours. Si ce n'était pas voulu, ouvrez votre compte.");
            case OPS_DB_BACKUP_MISSING -> new Copy("Exploitation : sauvegarde de la base manquante",
                    "Aucune sauvegarde de la base n'a été faite aujourd'hui (tâche alex-db-backup, 3 h).", "",
                    "Voir journalctl -u alex-db-backup.service sur l'hôte, puis DEPLOY.md, « Database backup ».");
            case ADMIN_OTP_ENABLED -> new Copy("Administration : double authentification activée",
                    "La double authentification de l'administrateur {actor} vient d'être activée (ou son appareil "
                            + "remplacé).", "",
                    "Si ce n'était pas prévu, réinitialisez son second facteur depuis l'administration.");
            case ADMIN_OTP_RESET -> new Copy("Administration : double authentification réinitialisée",
                    "{actor} vient de réinitialiser la double authentification de l'administrateur {target}. Ses "
                            + "sessions ont été fermées.", "",
                    "Si ce n'était pas prévu, vérifiez le journal des actions d'administration.");
            case ADMIN_OTP_RECOVERY_USED -> new Copy("Un code de récupération a été utilisé",
                    "Un code de récupération de votre double authentification vient d'être utilisé. Il vous en reste "
                            + "{remaining}.", "",
                    "Si ce n'était pas vous, faites réinitialiser votre second facteur par un autre administrateur.");
            case ADMIN_OTP_FAILURES -> new Copy("Double authentification bloquée",
                    "Trop de codes faux ont été saisis pour votre double authentification : elle est bloquée "
                            + "15 minutes.", "",
                    "Si ce n'était pas vous, changez votre mot de passe tout de suite.");
            case ASSISTANCE_REQUESTED -> new Copy("Assistance à distance demandée",
                    "{email} ({company}) demande une assistance à distance : « {reason} ». La demande attend une heure.",
                    "Ouvrir les demandes", "Connectez-vous depuis la console, avec RustDesk installé sur votre poste.");
            case ADMIN_SENSITIVE_ACTION -> new Copy("Administration : action sensible",
                    "{actor} vient de faire une action sensible : {action}.", "",
                    "Le détail est dans le journal des actions d'administration.");
            case LLM_KEY_CREATED -> new Copy("Une clé API a été créée",
                    "Une clé API « {name} » ({prefix}…) vient d'être créée sur votre compte alex-app.fr pour "
                            + "l'assistant IA.",
                    "Voir mes clés",
                    "Si vous n'êtes pas à l'origine de cette création, révoquez la clé et changez votre mot de passe.");
            case LLM_OFFER_GRANTED -> new Copy("L'assistant IA vous est offert",
                    "alex-app.fr vous offre l'assistant IA jusqu'au {until} (crédits : {budget} € par mois).",
                    "Commencer",
                    "Créez une clé API depuis votre compte, ou connectez le plugin Obsidian.");
            case LLM_ACCESS_ENDED -> new Copy("Votre accès à l'assistant IA a pris fin",
                    "Votre accès à l'assistant IA d'alex-app.fr a pris fin. Vos clés sont conservées mais refusées "
                            + "tant que l'accès n'est pas rétabli ; vos crédits achetés restent valables jusqu'à leur date.",
                    "Voir les tarifs",
                    "Vous pouvez aussi utiliser l'assistant avec la clé de votre propre fournisseur.");
            case LLM_BUDGET_THRESHOLD -> new Copy("Assistant IA : {percent} % de vos crédits utilisés",
                    "Vous avez utilisé {percent} % des crédits IA inclus dans votre offre ce mois-ci ({used} € sur "
                            + "{budget} €).", "Voir ma consommation",
                    "Les crédits inclus se renouvellent au début de la période suivante.");
            case LLM_BUDGET_REACHED -> new Copy("Assistant IA : crédits épuisés",
                    "Les crédits IA de votre offre sont épuisés pour cette période ({budget} €) : les nouvelles "
                            + "demandes sont refusées jusqu'au renouvellement.", "Recharger ou changer d'offre",
                    "Vous pouvez aussi utiliser l'assistant avec la clé de votre propre fournisseur.");
            case LLM_ADMIN_SPEND -> new Copy("Administration : dépense IA du mois",
                    "Le coût d'achat de l'IA a dépassé {amount} € ce mois-ci.", "",
                    "Le détail est dans le tableau de bord de l'administration.");
            case LLM_ADMIN_ROUTE_DOWN -> new Copy("Administration : route IA mise à l'écart",
                    "La route {route} échoue et a été mise à l'écart ; les requêtes basculent sur les suivantes.", "",
                    "Voir l'état des routes dans l'administration.");
            case LLM_ADMIN_NO_ROUTE -> new Copy("Administration : aucune route IA disponible",
                    "Une requête n'a trouvé aucune route utilisable : les clients reçoivent une erreur.", "",
                    "Vérifiez les fournisseurs, leurs clés et les routes actives.");
            case LLM_ADMIN_PROVIDER_KEY_REJECTED -> new Copy("Administration : clé de fournisseur refusée",
                    "Le fournisseur refuse la clé {key} (401/403) : elle a été mise à l'écart.", "",
                    "Remplacez-la dans l'administration (elle est probablement révoquée).");
            case BILLING_ORDER_PAID -> new Copy("Paiement reçu : {product}",
                    "Votre paiement de {amount} pour « {product} » est confirmé. La facture {number} est disponible dans votre compte.",
                    "Voir mes factures", "Merci de votre confiance.");
            case BILLING_PAYMENT_FAILED -> new Copy("Paiement refusé : {product}",
                    "Le paiement pour « {product} » n'a pas abouti.", "Mettre à jour mon moyen de paiement",
                    "Aucune somme n'a été prélevée pour ce paiement.");
            case BILLING_PAYMENT_ACTION_REQUIRED -> new Copy("Validez votre paiement : {product}",
                    "Votre banque demande une validation pour le paiement de « {product} ».", "Valider le paiement",
                    "Sans validation, l'abonnement passera en impayé à la fin du délai de grâce.");
            case BILLING_TRIAL_STARTED -> new Copy("Votre essai de {product} commence",
                    "Votre essai gratuit de « {product} » est ouvert jusqu'au {date}. Rien n'est prélevé pendant l'essai.",
                    "Voir mon abonnement", "Sans résiliation, la première échéance sera prélevée à la fin de l'essai.");
            case BILLING_TRIAL_ENDING -> new Copy("Votre essai de {product} se termine le {date}",
                    "Votre essai gratuit de « {product} » se termine le {date} ; la première échéance sera alors prélevée.",
                    "Gérer mon abonnement", "Vous pouvez résilier avant cette date depuis votre compte.");
            case BILLING_TRIAL_CONVERTED -> new Copy("Votre abonnement {product} continue",
                    "Votre essai s'est terminé et votre abonnement « {product} » est actif jusqu'au {date}.",
                    "Voir mes factures", "La première facture est disponible dans votre compte.");
            case BILLING_SUBSCRIPTION_STARTED -> new Copy("Votre abonnement {product} est actif",
                    "Votre abonnement « {product} » est actif jusqu'au {date}, puis renouvelé automatiquement.",
                    "Voir mon abonnement", "La facture est disponible dans votre compte.");
            case BILLING_SUBSCRIPTION_RENEWED -> new Copy("Abonnement renouvelé : {product}",
                    "Votre abonnement « {product} » est renouvelé jusqu'au {date}.", "Voir mes factures",
                    "La facture de la période est disponible dans votre compte.");
            case BILLING_SUBSCRIPTION_PAST_DUE -> new Copy("Échéance impayée : {product}",
                    "L'échéance de votre abonnement « {product} » n'a pas pu être prélevée. Votre accès est maintenu "
                            + "jusqu'au {date}.", "Mettre à jour mon moyen de paiement",
                    "De nouvelles tentatives de prélèvement auront lieu d'ici là.");
            case BILLING_SUBSCRIPTION_CANCEL_SCHEDULED -> new Copy("Résiliation enregistrée : {product}",
                    "Votre résiliation de l'abonnement « {product} » est enregistrée. Il reste actif jusqu'au {date}, puis "
                            + "prend fin ; aucune échéance ne sera plus prélevée.", "Voir mon abonnement",
                    "Vous pouvez annuler cette résiliation jusqu'à cette date depuis votre compte.");
            case BILLING_SUBSCRIPTION_CANCEL_REVOKED -> new Copy("Résiliation annulée : {product}",
                    "Votre abonnement « {product} » continue : la résiliation demandée est annulée.", "Voir mon abonnement",
                    "Il sera renouvelé automatiquement à chaque échéance.");
            case BILLING_SUBSCRIPTION_ENDED -> new Copy("Votre abonnement {product} a pris fin",
                    "Votre abonnement « {product} » a pris fin.", "Voir les tarifs",
                    "Vous pouvez vous réabonner à tout moment depuis votre compte.");
            case BILLING_PLAN_CHANGE_SCHEDULED -> new Copy("Changement d'offre prévu le {date}",
                    "Votre abonnement passera à l'offre « {product} » le {date}, à la fin de la période payée.",
                    "Gérer mon abonnement", "Vous pouvez annuler ce changement d'ici là.");
            case BILLING_SUBSCRIPTION_PRICE_CHANGE -> new Copy("Nouveau tarif de {product} au {date}",
                    "Le tarif de votre abonnement « {product} » passera à {amount} TTC à partir du {date}.",
                    "Gérer mon abonnement", "Vous pouvez résilier avant cette date depuis votre compte.");
            case BILLING_REFUND_ISSUED -> new Copy("Remboursement de {amount}",
                    "Un remboursement de {amount} pour « {product} » a été effectué ; l'avoir est disponible dans votre compte.",
                    "Voir mes factures", "Le délai de crédit dépend de votre banque.");
            case BILLING_INVOICE_ISSUED -> new Copy("Nouveau document {number}",
                    "Le document {number} est disponible dans votre compte.", "Voir mes factures",
                    "Il se télécharge depuis votre compte uniquement.");
            case BILLING_ADMIN_PAYMENT_ANOMALY -> new Copy("Administration : anomalie de paiement",
                    "Paiement inattendu pour {target} : attendu {expected}, reçu {received}.", "",
                    "Vérifiez le paiement chez le prestataire ; rien n'a été accordé.");
            case BILLING_ADMIN_DISPUTE -> new Copy("Administration : litige {state}",
                    "Contestation bancaire ({state}) sur la commande {order}, montant {amount}.", "",
                    "Répondez au litige chez le prestataire.");
            case BILLING_ADMIN_FULFILLMENT_FAILED -> new Copy("Administration : événement de paiement en échec",
                    "L'événement {event} ({type}) n'a pas pu être traité : {error}.", "",
                    "Le prestataire le renverra ; il peut aussi être rejoué depuis l'administration.");
            case BACKUP_RETENTION_STARTED -> new Copy("Vos sauvegardes sont conservées jusqu'au {date}",
                    "Votre abonnement a pris fin : vos sauvegardes sont conservées jusqu'au {date}, puis effacées.",
                    "Me réabonner", "En vous réabonnant d'ici là, vous les retrouvez intactes.");
            case BACKUP_RETENTION_ENDING -> new Copy("Vos sauvegardes seront effacées le {date}",
                    "Sans réabonnement, vos sauvegardes seront définitivement effacées le {date}.", "Me réabonner",
                    "Cet effacement est définitif.");
            case BACKUP_ERASED -> new Copy("Vos sauvegardes ont été effacées",
                    "Vos sauvegardes ont été effacées, 30 jours après la fin de votre abonnement. Votre compte est conservé.",
                    "Voir les tarifs", "Un nouvel abonnement repart d'une sauvegarde vide.");
            case LLM_CREDITS_ADDED -> new Copy("{amount} de crédits IA ajoutés",
                    "{amount} de crédits IA ont été ajoutés à votre compte ; ils sont valables jusqu'au {date}.",
                    "Voir mes crédits", "Ils sont utilisés après les crédits inclus dans votre offre.");
            case LLM_CREDITS_EXPIRING -> new Copy("{amount} de crédits IA expirent le {date}",
                    "{amount} de crédits IA de votre compte expirent le {date}.", "Voir mes crédits",
                    "Les crédits expirés ne sont pas remboursés.");
            case LLM_WALLET_LOW -> new Copy("Crédits IA bientôt épuisés",
                    "Il vous reste {remaining} de crédits IA achetés (sur {bought} lors du dernier achat).",
                    "Acheter des crédits", "Vos crédits inclus se renouvellent au début de la période suivante.");
            case LLM_ALLOWANCE_USED -> new Copy("Crédits IA inclus utilisés",
                    "Les crédits inclus dans votre offre pour cette période ({budget} €) sont utilisés : la consommation "
                            + "continue sur vos crédits achetés.", "Voir ma consommation",
                    "Les crédits inclus se renouvellent au début de la période suivante.");
            case LLM_ADMIN_LEDGER_MISMATCH -> new Copy("Administration : écart du grand livre des crédits IA",
                    "Le contrôle nocturne du grand livre des crédits IA trouve {count} écart(s).", "",
                    "Rien n'est corrigé automatiquement : voir GET /admin/llm/credits/check.");
        };
    }

    private static Copy english(Template template) {
        return switch (template) {
            case VERIFY_EMAIL -> new Copy("Confirm your email address",
                    "Welcome to alex-app.fr. Confirm your address to activate your account.",
                    "Confirm my address",
                    "This link is valid for 48 hours. If you did not create an account, ignore this message.");
            case ALREADY_REGISTERED -> new Copy("You already have an account",
                    "Someone (probably you) tried to create an account with this address, which already has one.",
                    "Forgot your password?",
                    "If it was not you, ignore this message: nothing changed on your account.");
            case RESET_PASSWORD -> new Copy("Reset your password",
                    "You asked for a new password for your alex-app.fr account.",
                    "Choose a new password",
                    "This link is valid for 1 hour and works once. If you did not ask, ignore this message.");
            case PASSWORD_CHANGED -> new Copy("Your password was changed",
                    "The password of your alex-app.fr account was just changed. Your other sessions and connected "
                            + "apps were signed out.",
                    "Forgot your password?",
                    "If you did not make this change, reset your password right away.");
            case CONFIRM_DELETION -> new Copy("Confirm the deletion of your account",
                    "You asked to delete your alex-app.fr account. Nothing is deleted until you confirm.",
                    "Delete my account for good",
                    "This link is valid for 30 minutes and works once. Your encrypted backup will be erased at once, with "
                            + "no grace period. If you did not ask, change your password.");
            case ACCOUNT_DELETED -> new Copy("Your account was deleted",
                    "Your alex-app.fr account and its data were deleted.", "",
                    "Thank you for using alex-app.fr.");
            case DEVICE_REVOKED -> new Copy("A device was removed from your backup",
                    "A device was just removed from your alex-app.fr account: it no longer has access to the "
                            + "encrypted backup, and the keys will be renewed by one of your other computers as soon as "
                            + "it is on. Files already on the removed device are only protected by its disk encryption.",
                    "See my devices",
                    "If you did not remove it, change your password right away.");
            case BACKUP_QUOTA_80 -> new Copy("Your backup reaches 80 % of its volume",
                    "The encrypted backup of your alex-app.fr account uses 80 % of your plan's volume. Deleted or "
                            + "replaced contents are freed after 30 days.",
                    "See my backup",
                    "Once the volume is full, uploads stop (nothing is lost on your computers).");
            case BACKUP_QUOTA_FULL -> new Copy("Your backup is full",
                    "The encrypted backup of your alex-app.fr account reached your plan's volume: uploads are stopped. "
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
                    "The encrypted backup of your alex-app.fr account was just replaced by the vault of one of your "
                            + "computers. The other computers must join it again.",
                    "See my backup",
                    "If you did not replace it, change your password right away.");
            case BACKUP_MASS_DELETE -> new Copy("Mass deletion confirmed on a computer",
                    "On one of your computers, the deletion of many files was confirmed and sent to the backup.",
                    "See my backup",
                    "Contents stay recoverable for 30 days. If it was not intended, open your account.");
            case OPS_DB_BACKUP_MISSING -> new Copy("Operations: database backup missing",
                    "No database backup was made today (alex-db-backup job, 3:00).", "",
                    "See journalctl -u alex-db-backup.service on the host, then DEPLOY.md, \"Database backup\".");
            case ADMIN_OTP_ENABLED -> new Copy("Administration: two-factor authentication enabled",
                    "Two-factor authentication of the administrator {actor} was just enabled (or its device replaced).",
                    "", "If this was not planned, reset their second factor from the administration.");
            case ADMIN_OTP_RESET -> new Copy("Administration: two-factor authentication reset",
                    "{actor} just reset the two-factor authentication of the administrator {target}. Their sessions "
                            + "were closed.", "",
                    "If this was not planned, check the administration log.");
            case ADMIN_OTP_RECOVERY_USED -> new Copy("A recovery code was used",
                    "A recovery code of your two-factor authentication was just used. {remaining} left.", "",
                    "If it was not you, have another administrator reset your second factor.");
            case ADMIN_OTP_FAILURES -> new Copy("Two-factor authentication locked",
                    "Too many wrong codes were entered for your two-factor authentication: it is locked for 15 minutes.",
                    "", "If it was not you, change your password right away.");
            case ASSISTANCE_REQUESTED -> new Copy("Remote assistance requested",
                    "{email} ({company}) asks for remote assistance: \"{reason}\". The request waits one hour.",
                    "Open the requests", "Connect from the console, with RustDesk installed on your computer.");
            case ADMIN_SENSITIVE_ACTION -> new Copy("Administration: sensitive action",
                    "{actor} just made a sensitive action: {action}.", "",
                    "The details are in the administration log.");
            case LLM_KEY_CREATED -> new Copy("An API key was created",
                    "An API key \"{name}\" ({prefix}…) was just created on your alex-app.fr account for the AI assistant.",
                    "See my keys", "If you did not create it, revoke the key and change your password.");
            case LLM_OFFER_GRANTED -> new Copy("The AI assistant is offered to you",
                    "alex-app.fr offers you the AI assistant until {until} (credits: {budget} € a month).",
                    "Get started", "Create an API key from your account, or connect the Obsidian plugin.");
            case LLM_ACCESS_ENDED -> new Copy("Your access to the AI assistant ended",
                    "Your access to the alex-app.fr AI assistant ended. Your keys are kept but refused until the access "
                            + "comes back; credits you bought stay valid until their date.",
                    "See the plans", "You can also use the assistant with your own provider's key.");
            case LLM_BUDGET_THRESHOLD -> new Copy("AI assistant: {percent} % of your credits used",
                    "You used {percent} % of the AI credits included in your plan this month ({used} € of {budget} €).",
                    "See my usage", "Included credits renew at the start of the next period.");
            case LLM_BUDGET_REACHED -> new Copy("AI assistant: credits used up",
                    "The AI credits of your plan are used up for this period ({budget} €): new requests are refused "
                            + "until the renewal.", "Top up or change plan",
                    "You can also use the assistant with your own provider's key.");
            case LLM_ADMIN_SPEND -> new Copy("Administration: AI spend of the month",
                    "The AI purchase cost went over {amount} € this month.", "", "See the administration dashboard.");
            case LLM_ADMIN_ROUTE_DOWN -> new Copy("Administration: AI route set aside",
                    "The route {route} fails and was set aside; requests fail over to the next ones.", "",
                    "See the routes' health in the administration.");
            case LLM_ADMIN_NO_ROUTE -> new Copy("Administration: no AI route available",
                    "A request found no usable route: customers get an error.", "",
                    "Check the providers, their keys and the active routes.");
            case LLM_ADMIN_PROVIDER_KEY_REJECTED -> new Copy("Administration: provider key refused",
                    "The provider refuses the key {key} (401/403): it was set aside.", "",
                    "Replace it in the administration (it is probably revoked).");
            case BILLING_ORDER_PAID -> new Copy("Payment received: {product}",
                    "Your payment of {amount} for “{product}” is confirmed. Invoice {number} is in your account.",
                    "See my invoices", "Thank you.");
            case BILLING_PAYMENT_FAILED -> new Copy("Payment declined: {product}",
                    "The payment for “{product}” did not go through.", "Update my payment method",
                    "Nothing was charged for this payment.");
            case BILLING_PAYMENT_ACTION_REQUIRED -> new Copy("Confirm your payment: {product}",
                    "Your bank asks you to confirm the payment of “{product}”.", "Confirm the payment",
                    "Without it, the subscription becomes past due at the end of the grace period.");
            case BILLING_TRIAL_STARTED -> new Copy("Your trial of {product} starts",
                    "Your free trial of “{product}” runs until {date}. Nothing is charged during the trial.",
                    "See my subscription", "Unless canceled, the first payment is taken at the end of the trial.");
            case BILLING_TRIAL_ENDING -> new Copy("Your trial of {product} ends on {date}",
                    "Your free trial of “{product}” ends on {date}; the first payment will then be taken.",
                    "Manage my subscription", "You can cancel before that date from your account.");
            case BILLING_TRIAL_CONVERTED -> new Copy("Your subscription {product} goes on",
                    "Your trial ended and your subscription “{product}” is active until {date}.",
                    "See my invoices", "The first invoice is in your account.");
            case BILLING_SUBSCRIPTION_STARTED -> new Copy("Your subscription {product} is active",
                    "Your subscription “{product}” is active until {date}, then renewed automatically.",
                    "See my subscription", "The invoice is in your account.");
            case BILLING_SUBSCRIPTION_RENEWED -> new Copy("Subscription renewed: {product}",
                    "Your subscription “{product}” is renewed until {date}.", "See my invoices",
                    "The period's invoice is in your account.");
            case BILLING_SUBSCRIPTION_PAST_DUE -> new Copy("Payment past due: {product}",
                    "The payment of your subscription “{product}” failed. Your access is kept until {date}.",
                    "Update my payment method", "New attempts will be made until then.");
            case BILLING_SUBSCRIPTION_CANCEL_SCHEDULED -> new Copy("Cancellation recorded: {product}",
                    "Your cancellation of “{product}” is recorded. It stays active until {date}, then ends; nothing more "
                            + "will be charged.", "See my subscription",
                    "You can withdraw this cancellation until then from your account.");
            case BILLING_SUBSCRIPTION_CANCEL_REVOKED -> new Copy("Cancellation withdrawn: {product}",
                    "Your subscription “{product}” goes on: the cancellation is withdrawn.", "See my subscription",
                    "It renews automatically at each period.");
            case BILLING_SUBSCRIPTION_ENDED -> new Copy("Your subscription {product} ended",
                    "Your subscription “{product}” ended.", "See the offers",
                    "You can subscribe again at any time from your account.");
            case BILLING_PLAN_CHANGE_SCHEDULED -> new Copy("Offer change on {date}",
                    "Your subscription moves to “{product}” on {date}, at the end of the paid period.",
                    "Manage my subscription", "You can cancel this change until then.");
            case BILLING_SUBSCRIPTION_PRICE_CHANGE -> new Copy("New price of {product} from {date}",
                    "The price of your subscription “{product}” becomes {amount} incl. VAT from {date}.",
                    "Manage my subscription", "You can cancel before that date from your account.");
            case BILLING_REFUND_ISSUED -> new Copy("Refund of {amount}",
                    "A refund of {amount} for “{product}” was made; the credit note is in your account.",
                    "See my invoices", "The delay depends on your bank.");
            case BILLING_INVOICE_ISSUED -> new Copy("New document {number}",
                    "Document {number} is in your account.", "See my invoices",
                    "It is downloaded from your account only.");
            case BILLING_ADMIN_PAYMENT_ANOMALY -> new Copy("Administration: payment anomaly",
                    "Unexpected payment for {target}: expected {expected}, received {received}.", "",
                    "Check the payment at the provider; nothing was granted.");
            case BILLING_ADMIN_DISPUTE -> new Copy("Administration: dispute {state}",
                    "Bank dispute ({state}) on order {order}, amount {amount}.", "",
                    "Answer the dispute at the provider.");
            case BILLING_ADMIN_FULFILLMENT_FAILED -> new Copy("Administration: payment event failed",
                    "Event {event} ({type}) could not be processed: {error}.", "",
                    "The provider will send it again; it can also be replayed from the administration.");
            case BACKUP_RETENTION_STARTED -> new Copy("Your backups are kept until {date}",
                    "Your subscription ended: your backups are kept until {date}, then erased.",
                    "Subscribe again", "Subscribe again before then to find them intact.");
            case BACKUP_RETENTION_ENDING -> new Copy("Your backups will be erased on {date}",
                    "Without a new subscription, your backups will be erased for good on {date}.", "Subscribe again",
                    "This erasure is final.");
            case BACKUP_ERASED -> new Copy("Your backups were erased",
                    "Your backups were erased, 30 days after the end of your subscription. Your account is kept.",
                    "See the offers", "A new subscription starts from an empty backup.");
            case LLM_CREDITS_ADDED -> new Copy("{amount} of AI credits added",
                    "{amount} of AI credits were added to your account; they are valid until {date}.",
                    "See my credits", "They are used after the credits included in your offer.");
            case LLM_CREDITS_EXPIRING -> new Copy("{amount} of AI credits expire on {date}",
                    "{amount} of AI credits of your account expire on {date}.", "See my credits",
                    "Expired credits are not refunded.");
            case LLM_WALLET_LOW -> new Copy("AI credits running low",
                    "{remaining} of bought AI credits are left (of {bought} at the last purchase).",
                    "Buy credits", "Your included credits renew at the start of the next period.");
            case LLM_ALLOWANCE_USED -> new Copy("Included AI credits used",
                    "The credits included in your offer for this period ({budget} €) are used: consumption goes on "
                            + "with your bought credits.", "See my usage",
                    "The included credits renew at the start of the next period.");
            case LLM_ADMIN_LEDGER_MISMATCH -> new Copy("Administration: AI credits ledger mismatch",
                    "The nightly check of the AI credits ledger finds {count} mismatch(es).", "",
                    "Nothing is corrected automatically: see GET /admin/llm/credits/check.");
        };
    }
}
