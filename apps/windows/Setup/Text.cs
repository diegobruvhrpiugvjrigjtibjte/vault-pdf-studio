using System.Collections.Generic;

namespace VaultTools.Setup
{
    /// <summary>Testi dell'installatore: inglese di partenza, italiano con il selettore in alto (o con /it).</summary>
    public static class Text
    {
        public static bool It = false;

        public static string T(string key, params object[] a)
        {
            if (!Map.TryGetValue(key, out var v)) return key;
            var s = It ? v.it : v.en;
            return a.Length > 0 ? string.Format(s, a) : s;
        }

        static readonly Dictionary<string, (string en, string it)> Map = new Dictionary<string, (string, string)>
        {
            ["app.desc"] = ("Join, split, sign, compress and encrypt PDFs", "Unisci, dividi, firma, comprimi e cifra i PDF"),
            ["side.tag"] = ("PDF tools that keep your files on your device. Without account and without internet.", "Strumenti PDF che tengono i file sul tuo dispositivo. Senza account e senza internet."),
            ["side.s1"] = ("Options", "Opzioni"), ["side.s2"] = ("Installation", "Installazione"), ["side.s3"] = ("Done", "Fatto"),
            ["side.u1"] = ("Confirm", "Conferma"), ["side.u2"] = ("Removal", "Rimozione"),
            ["side.free"] = ("Free for everyone · public source code", "Gratis per tutti · codice sorgente pubblico"),

            ["w.title"] = ("Install Vault PDF Studio", "Installa Vault PDF Studio"),
            ["w.title.up"] = ("Update Vault PDF Studio", "Aggiorna Vault PDF Studio"),
            ["w.lead"] = ("Join, split, sign, black out, clean, compress and encrypt PDFs. Everything happens on this computer: the program never connects to the internet.", "Unisci, dividi, firma, oscura, ripulisci, comprimi e cifra i PDF. Succede tutto su questo computer: il programma non si collega mai a internet."),
            ["w.lead.up"] = ("Version {0} is installed. It will be replaced by version {1}: your settings stay as they are.", "È installata la versione {0}. Verrà sostituita dalla versione {1}: le tue impostazioni restano come sono."),
            ["w.folder"] = ("Install folder", "Cartella di installazione"), ["w.change"] = ("Change…", "Cambia…"),
            ["w.space"] = ("Space needed: {0}. No administrator rights needed: it is installed for your account only.", "Spazio necessario: {0}. Non servono permessi di amministratore: viene installato solo per il tuo account."),
            ["w.desktop"] = ("Create a shortcut on the desktop", "Crea un collegamento sul desktop"),
            ["w.assoc"] = ("Add Vault PDF Studio to \"Open with\" for PDF files", "Aggiungi Vault PDF Studio ad \"Apri con\" per i file PDF"),
            
            
            ["w.license"] = ("By installing you accept the license (vaultsemplice.com/license): free for everyone, also for work. No account, no tracking, no connection to the internet.", "Installando accetti la licenza (vaultsemplice.com/license): gratis per tutti, anche per lavoro. Nessun account, nessun tracciamento, nessun collegamento a internet."),
            ["b.install"] = ("Install", "Installa"), ["b.update"] = ("Update", "Aggiorna"), ["b.cancel"] = ("Cancel", "Annulla"), ["b.close"] = ("Close", "Chiudi"),
            ["b.finish"] = ("Finish", "Fine"), ["b.retry"] = ("Try again", "Riprova"), ["b.closeapp"] = ("Close it and continue", "Chiudilo e continua"),

            ["p.title"] = ("Installing…", "Installazione in corso…"),
            ["step.copy"] = ("Copying the app files", "Copia dei file dell'app"), ["step.finish"] = ("Preparing the uninstaller", "Preparazione del programma di disinstallazione"),
            ["step.shortcuts"] = ("Creating shortcuts", "Creazione dei collegamenti"), ["step.register"] = ("Registering with Windows", "Registrazione in Windows"),
            ["step.done"] = ("Done", "Fatto"),

            ["d.title"] = ("Vault PDF Studio is ready", "Vault PDF Studio è pronto"),
            ["d.lead"] = ("You will find it in the Start menu. On a PDF, press the right button and choose \"Open with\".", "Lo trovi nel menu Start. Su un PDF, premi il tasto destro e scegli \"Apri con\"."),
            ["d.launch"] = ("Open Vault PDF Studio now", "Apri Vault PDF Studio adesso"),

            ["running"] = ("Vault PDF Studio is open. Close it to continue.", "Vault PDF Studio è aperto. Chiudilo per continuare."),
            ["err.title"] = ("Installation failed", "Installazione non riuscita"),
            ["err.payload"] = ("This installer is incomplete. Download it again from pdf-studio.vaultsemplice.com.", "Questo installatore è incompleto. Scaricalo di nuovo da pdf-studio.vaultsemplice.com."),
            ["err.folder"] = ("Choose an empty folder or the current Vault PDF Studio folder.", "Scegli una cartella vuota oppure quella attuale di Vault PDF Studio."),

            ["u.title"] = ("Uninstall Vault PDF Studio", "Disinstalla Vault PDF Studio"),
            ["u.lead"] = ("The app will be removed from this PC.", "L'app verrà rimossa da questo PC."),
            
            ["u.go"] = ("Uninstall", "Disinstalla"), ["u.progress"] = ("Removing…", "Rimozione in corso…"),
            ["un.step.close"] = ("Closing the app", "Chiusura dell'app"), ["un.step.files"] = ("Removing files", "Rimozione dei file"),
            ["un.step.links"] = ("Removing shortcuts and file types", "Rimozione di collegamenti e tipi di file"), ["un.step.done"] = ("Done", "Fatto"),
            ["u.done"] = ("Vault PDF Studio has been removed", "Vault PDF Studio è stato rimosso"),
            ["u.keep"] = ("Your documents are not touched.", "I tuoi documenti non vengono toccati."),
            ["u.done.lead"] = ("Your documents are not touched.", "I tuoi documenti non vengono toccati."),
            ["u.none"] = ("Vault PDF Studio is not installed for this account.", "Vault PDF Studio non è installato per questo account."),
        };
    }
}
