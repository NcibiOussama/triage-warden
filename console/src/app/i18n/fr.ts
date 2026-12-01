import { MessageKey } from './en';

/** French texts. The type forces this file to have every key of en.ts. */
export const fr: Record<MessageKey, string> = {
  'app.skip': 'Aller au contenu',
  'nav.main': 'Principal',
  'nav.status': 'État',
  'nav.findings': 'Résultats',
  'nav.howItWorks': 'Fonctionnement',
  'nav.settings': 'Paramètres',

  'status.title': 'État de la plateforme',
  'status.subtitle': 'Indique si les trois parties de Triage Warden fonctionnent.',
  'status.checkAgain': 'Vérifier à nouveau',
  'status.services': 'Services',
  'status.col.service': 'Service',
  'status.col.technology': 'Technologie',
  'status.col.status': 'État',
  'status.console': 'Console',
  'status.controlPlane': 'Plan de contrôle',
  'status.agentRuntime': "Moteur de l'agent",
  'status.version': '{technology}, version {version}',
  'status.up': 'En marche',
  'status.down': 'Arrêté',
  'status.checking': 'Vérification',
  'status.unknown': 'Inconnu',

  'how.title': 'Fonctionnement',
  'how.planned': 'Prévu : étape 5 de la feuille de route',
  'how.intro':
    "L'agent ne touche jamais lui-même à un fichier ou à un dépôt. Il demande, et le plan de contrôle décide. Voici le chemin d'une demande.",
  'how.cardTitle': "Une demande d'outil",
  'how.legendAgent': "Moteur de l'agent (Python)",
  'how.legendPlane': 'Plan de contrôle (Spring)',
  'how.diagramTitle':
    "Schéma des six étapes d'une demande d'outil. Les étapes sont listées à côté.",
  'how.refused.title': 'Si ce n’est pas autorisé',
  'how.refused.detail': 'bloqué, ou un humain décide',
  'how.step1.title': "L'agent demande un outil",
  'how.step1.detail': 'exemple : lire un fichier',
  'how.step1.text':
    'Le modèle veut lire un fichier, chercher dans le code ou lancer un test. Il ne peut pas le faire lui-même : il envoie une demande.',
  'how.step2.title': 'La passerelle la reçoit',
  'how.step2.detail': 'la seule porte vers les outils',
  'how.step2.text':
    'Chaque demande arrive au même endroit, donc rien ne peut contourner les contrôles.',
  'how.step3.title': 'Contrôle de la politique',
  'how.step3.detail': 'cet outil est-il autorisé ?',
  'how.step3.text':
    'La politique du projet indique les outils et les chemins autorisés. Une demande refusée est bloquée. Une demande sensible attend un humain.',
  'how.step4.title': "Le bac à sable lance l'outil",
  'how.step4.detail': 'conteneur sans réseau',
  'how.step4.text':
    "L'outil s'exécute dans un conteneur verrouillé, loin des secrets et d'Internet.",
  'how.step5.title': "Trace d'audit enregistrée",
  'how.step5.detail': 'qui, quoi, quand, résultat',
  'how.step5.text':
    "Chaque action est notée, pour qu'un humain puisse revoir ce que l'agent a fait.",
  'how.step6.title': 'Le résultat revient',
  'how.step6.detail': "l'agent continue sa boucle",
  'how.step6.text':
    "L'agent lit le résultat et décide de l'étape suivante, ou donne son verdict.",

  'severity.critical': 'Critique',
  'severity.high': 'Élevée',
  'severity.medium': 'Moyenne',
  'severity.low': 'Faible',

  'findings.title': 'Résultats',
  'findings.subtitle':
    'Ce que les scanners ont signalé. Importez un rapport pour voir ses résultats.',
  'findings.import.title': 'Importer un rapport',
  'findings.import.help':
    'Un fichier SARIF, le format que Semgrep et la plupart des scanners peuvent produire. 10 Mo maximum.',
  'findings.import.file': 'Fichier SARIF',
  'findings.import.source': 'Code source (facultatif)',
  'findings.import.sourceHelp':
    "Un zip du projet analysé. Avec lui, le modèle voit le code autour de chaque résultat au lieu d'une seule ligne. 50 Mo maximum.",
  'findings.import.button': 'Importer',
  'findings.import.importing': 'Importation',
  'findings.report': 'Rapport',
  'findings.reportOption': '{name} ({total})',
  'findings.importedAt': 'Importé le {date} depuis {tool}',
  'findings.delete': 'Supprimer ce rapport',
  'findings.confirmDelete': 'Confirmer la suppression',
  'findings.cancel': 'Annuler',
  'findings.total': '{total} résultats',
  'findings.withSource': 'Code source conservé pour {count} fichiers',
  'findings.withoutSource':
    'Pas de code source : le modèle ne voit que les lignes du rapport',
  'findings.noReport': 'Aucun rapport. Importez-en un pour commencer.',
  'findings.noFinding': 'Ce rapport ne contient aucun résultat.',
  'findings.loading': 'Chargement.',
  'findings.loadFailed':
    'Impossible de charger les résultats. Le plan de contrôle est-il démarré ?',
  'findings.col.severity': 'Gravité',
  'findings.col.rule': 'Règle',
  'findings.col.message': 'Message',
  'findings.col.location': 'Emplacement',
  'findings.noLocation': 'Aucun emplacement',
  'findings.page': 'Page {page} sur {pages}',
  'findings.previous': 'Précédent',
  'findings.next': 'Suivant',
  'findings.error.noFile': "Choisissez d'abord un fichier.",
  'findings.error.not_sarif': "Ce fichier n'est pas un rapport SARIF.",
  'findings.error.too_many_findings':
    'Ce rapport contient plus de 5 000 résultats. Découpez-le et importez les parties.',
  'findings.error.file_too_large': 'Ce fichier dépasse 10 Mo.',
  'findings.error.not_a_zip': "Le fichier de code source n'est pas une archive zip.",
  'findings.error.source_too_large':
    "L'archive de code source est trop volumineuse une fois ouverte, ou contient trop de fichiers.",
  'findings.error.source_file_too_large': "L'archive de code source dépasse 50 Mo.",
  'findings.error.not_found': "Ce rapport n'existe plus.",
  'findings.error.generic': "Le rapport n'a pas pu être importé. Réessayez.",

  'verdict.TRUE_POSITIVE': 'Vrai positif',
  'verdict.FALSE_POSITIVE': 'Faux positif',
  'verdict.NEEDS_REVIEW': 'À vérifier',
  'triage.col': 'Verdict',
  'triage.run': 'Trier',
  'triage.again': 'Trier à nouveau',
  'triage.running': 'Analyse',
  'triage.confidence': 'Sûr à {confidence} %',
  'triage.by': 'Par {model}',
  'triage.context.file': 'A vu le fichier entier ({lines} lignes)',
  'triage.context.method': 'A vu la méthode autour du résultat ({lines} lignes)',
  'triage.context.window': 'A vu {lines} lignes autour du résultat',
  'triage.context.snippet': "N'a vu que les lignes du rapport",
  'triage.notice':
    "Un verdict est l'avis d'un modèle d'IA. Chacun indique la quantité de code que le modèle a vue. Vérifiez-le avant d'agir.",
  'triage.error.no_provider':
    "Aucun fournisseur LLM n'est configuré. Ajoutez-en un dans les Paramètres.",
  'triage.error.provider_unauthorized':
    'Le fournisseur a refusé la clé API. Vérifiez la clé dans les Paramètres.',
  'triage.error.provider_rate_limited':
    'Le fournisseur limite les requêtes. Attendez un instant et réessayez.',
  'triage.error.provider_model_not_found':
    'Le fournisseur ne connaît pas ce modèle. Vérifiez le nom du modèle dans les Paramètres.',
  'triage.error.provider_unreachable':
    "Le fournisseur n'a pas répondu. Vérifiez son adresse dans les Paramètres et votre connexion.",
  'triage.error.provider_refused': "Le modèle a refusé d'analyser ce résultat.",
  'triage.error.provider_address_refused': "L'adresse du fournisseur n'est plus autorisée.",
  'triage.error.bad_model_output':
    "Le modèle n'a pas répondu dans le format attendu. Réessayez, ou utilisez un modèle plus puissant.",
  'triage.error.not_found': "Ce résultat n'existe plus.",
  'triage.error.generic': 'Le tri a échoué. Réessayez.',

  'settings.title': 'Paramètres',
  'settings.subtitle': 'Tout ce qui peut être modifié dans Triage Warden.',
  'settings.general': 'Général',
  'settings.generalHelp': 'Ces deux choix sont enregistrés dans ce navigateur uniquement.',
  'settings.language': 'Langue',
  'settings.theme': 'Thème',
  'settings.theme.system': 'Comme le système',
  'settings.theme.light': 'Clair',
  'settings.theme.dark': 'Sombre',

  'settings.llm.title': 'Fournisseurs LLM',
  'settings.llm.help':
    "Les services d'IA que Triage Warden peut appeler. Le fournisseur par défaut est celui utilisé pour le triage.",
  'settings.llm.keyNotice':
    'Les clés API sont chiffrées sur le serveur. Elles peuvent être remplacées, mais jamais affichées à nouveau.',
  'settings.llm.noLoginWarning':
    "La connexion n'est pas encore développée : toute personne qui peut ouvrir cette console peut modifier ces paramètres. Gardez-la sur votre propre machine.",
  'settings.llm.add': 'Ajouter un fournisseur',
  'settings.llm.empty': 'Aucun fournisseur. Ajoutez-en un pour préparer le triage.',
  'settings.llm.loading': 'Chargement des fournisseurs.',
  'settings.llm.loadFailed':
    "Impossible de charger les fournisseurs. Le plan de contrôle est-il démarré ?",
  'settings.llm.col.name': 'Nom',
  'settings.llm.col.kind': 'Type',
  'settings.llm.col.address': 'Adresse',
  'settings.llm.col.model': 'Modèle',
  'settings.llm.col.key': 'Clé API',
  'settings.llm.col.actions': 'Actions',
  'settings.llm.default': 'Par défaut',
  'settings.llm.makeDefault': 'Définir par défaut',
  'settings.llm.edit': 'Modifier',
  'settings.llm.delete': 'Supprimer',
  'settings.llm.confirmDelete': 'Confirmer la suppression',
  'settings.llm.cancel': 'Annuler',
  'settings.llm.noKey': 'Aucune clé',
  'settings.llm.keySaved': 'Enregistrée',
  'settings.llm.keyEnding': 'Se termine par {last4}',
  'settings.llm.kind.OPENAI_COMPATIBLE': 'Compatible OpenAI',
  'settings.llm.kind.ANTHROPIC': 'Anthropic (Claude)',

  'settings.llm.form.addTitle': 'Nouveau fournisseur',
  'settings.llm.form.editTitle': 'Modifier {name}',
  'settings.llm.form.preset': 'Partir de',
  'settings.llm.form.presetCustom': 'Personnalisé',
  'settings.llm.form.presetHelp': "Remplit le type et l'adresse pour un service connu.",
  'settings.llm.form.name': 'Nom',
  'settings.llm.form.kind': 'Type',
  'settings.llm.form.address': 'Adresse',
  'settings.llm.form.addressHelp': 'Doit commencer par https:// et être une adresse publique.',
  'settings.llm.form.model': 'Modèle',
  'settings.llm.form.modelHelp':
    'Le nom exact du modèle, tel qu’il est écrit dans la documentation du fournisseur.',
  'settings.llm.form.key': 'Clé API',
  'settings.llm.form.keyHelpNew': 'Laissez vide pour un service sans clé.',
  'settings.llm.form.keyHelpEdit': 'Laissez vide pour garder la clé actuelle.',
  'settings.llm.form.save': 'Enregistrer',
  'settings.llm.form.saving': 'Enregistrement',

  'settings.error.name_taken': 'Un autre fournisseur porte déjà ce nom.',
  'settings.error.base_url_invalid': "Ce n'est pas une adresse valide.",
  'settings.error.base_url_not_https':
    "L'adresse doit commencer par https://, pour que la clé ne soit jamais envoyée en clair.",
  'settings.error.base_url_private_address':
    "Cette adresse pointe vers le réseau interne du serveur. Seules les adresses publiques sont autorisées.",
  'settings.error.base_url_unresolvable': "Cette adresse n'existe pas ou est introuvable.",
  'settings.error.api_key_required_on_address_change':
    "L'adresse a changé. Saisissez à nouveau la clé API : une clé enregistrée n'est jamais envoyée à une nouvelle adresse.",
  'settings.error.anthropic_address':
    "L'API Claude n'a qu'une adresse : https://api.anthropic.com",
  'settings.error.not_found': "Ce fournisseur n'existe plus.",
  'settings.error.required': "Renseignez le nom, l'adresse et le modèle.",
  'settings.error.generic':
    "La modification n'a pas pu être enregistrée. Vérifiez les valeurs et réessayez.",
};
