# Vault PDF Studio

[English](README.md) · [Italiano](README.it.md)

Strumenti gratuiti per i PDF, con codice sorgente pubblico, che funzionano interamente nel browser. I documenti non
vengono caricati: si aprono, si modificano e si salvano sul tuo dispositivo.

**App:** https://pdf-studio.vaultsemplice.com/

![Vault PDF Studio](public/img/studio-it.webp)

## Download

- [Ultima release](https://github.com/diegobruvhrpiugvjrigjtibjte/vault-pdf-studio/releases/latest): zip del sito pronto da pubblicare, con il suo SHA-256
- [Codice sorgente ZIP](https://github.com/diegobruvhrpiugvjrigjtibjte/vault-pdf-studio/archive/refs/heads/main.zip)

## Funzioni

Gli strumenti lavorano tutti sullo stesso documento: apri i file una volta, fai tutto, salvi alla fine.

- **Pagine**: unire PDF e immagini, trascinare per riordinare, ruotare, duplicare, eliminare, aggiungere pagine bianche, invertire l'ordine, alternare due file scansionati un lato alla volta
- **Dividi**: un file per pagina, ogni tot pagine, per intervalli, le pagine selezionate o per peso, per esempio massimo 5 MB
- **Modifica il testo**: clicca su un paragrafo e scrivi, con il carattere del PDF; le righe si sistemano da sole. Sposta o elimina un testo, trova e sostituisci in tutte le pagine. Le parole vecchie vengono tolte dal file
- **Firma e disegna**: testo nuovo, firma disegnata, scritta o presa da una foto, immagini, link, evidenziatore, penna, linee, frecce, riquadri, ellissi, spunte, data
- **Numeri di pagina, intestazione e filigrana**
- **Dati nascosti**: mostra autore, azienda, date, programmi, luogo delle foto, commenti, file allegati, script e versioni precedenti del testo, e li lascia fuori quando salvi
- **Oscura**: a mano, per parola o per tipo di dato (email, telefoni, IBAN, codici fiscali, carte di pagamento)
- **Password**: cifratura AES-256, limiti a stampa, copia e modifica; toglie una password che conosci
- **Comprimi**, **converti** in JPG, PNG o testo, cambia il **formato del foglio** o metti più pagine su un foglio
- Annulla e ripeti, menu del tasto destro, scorciatoie da tastiera, italiano e inglese, tema chiaro e scuro
- Nessun account, nessun tracciamento, nessun file caricato da altri siti

## Un rettangolo nero non basta

Molti programmi disegnano un riquadro sopra le parole e le lasciano nel file, dove chiunque può selezionarle e copiarle.
Qui la pagina viene ricostruita come immagine senza quelle parole, quindi sotto il segno non resta niente. Lo studio cerca
anche le parole che qualcuno ha coperto con un rettangolo usando un altro programma.

![Dati nascosti](public/img/hidden-it.webp)

Una pagina oscurata non ha più testo da selezionare o cercare. La ricerca dei dati personali aiuta, ma può lasciarsi
sfuggire qualcosa: rileggi il documento prima di condividerlo.

## Limiti

- 300 MB per file e 3000 pagine in tutto; il vero limite è la memoria del dispositivo
- La firma è un'immagine, non una firma digitale con certificato. Salvare un file che ha già una firma digitale la rende non più valida
- Spesso un PDF contiene solo le lettere che usa: una parola con una lettera mancante prende un carattere standard simile, e lo studio lo dice. Modificare un paragrafo non sposta il resto della pagina
- Il testo dentro scansioni, immagini e campi dei moduli non si può riscrivere (niente OCR)
- Una password dimenticata non si può recuperare
- I limiti a stampa e copia sono rispettati dalla maggior parte dei lettori, ma non sono cifratura
- Provato in Chrome su computer. Non ancora provato su un telefono vero, né in Firefox e Safari

## Controllalo tu

Apri lo studio, premi F12 e guarda la scheda Rete mentre lavori: il documento non esce. Il sito vieta inoltre alle proprie
pagine di contattare altri siti, con una Content Security Policy (`public/_headers`).

## Avviarlo sul proprio computer

Il sito è statico: non c'è niente da compilare. Serve Node.js 20 o successivo.

```bash
npm run check   # tutti i file caricati dalle pagine esistono, nessun dato privato nel sito
npm test        # pagine, dati nascosti, password, segni, moduli: le prove guardano dentro i file salvati
npm run dev     # anteprima locale con wrangler (scaricato da npx)
```

Va bene anche un server statico qualsiasi, per esempio `python -m http.server --directory public`.

La struttura delle cartelle e l'elenco delle librerie sono nel [README inglese](README.md#structure).

## Documenti

- [Changelog](CHANGELOG.md)
- [Come contribuire](CONTRIBUTING.md)
- [Sicurezza](SECURITY.md)
- [Licenza](LICENSE), [permessi aggiuntivi](PERMISSIONS.md), [licenza commerciale](COMMERCIAL.md)

## Licenza

Copyright 2026 Diego Lacarbonara. Il codice è pubblico ma non è open source: è distribuito con la [licenza PolyForm Noncommercial 1.0.0](LICENSE), come Vault Semplice, con [permessi aggiuntivi](PERMISSIONS.md). Il sito pdf-studio.vaultsemplice.com è gratuito per tutti, anche per lavoro, e i documenti sono tuoi. Chiunque può leggere e provare il codice. Per metterlo in un prodotto o servizio che produce guadagno serve una [licenza commerciale](COMMERCIAL.md). Inviando un contributo accetti che Diego Lacarbonara lo distribuisca con la licenza di questo repository e con licenze commerciali.

Fa parte dei progetti di [Vault Semplice](https://vaultsemplice.com/progetti).
