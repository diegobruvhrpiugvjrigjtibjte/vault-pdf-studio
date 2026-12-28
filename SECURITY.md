# Security

([Italiano](#italiano))

## How the project works

Vault PDF Studio is a static site. Documents are opened, changed and saved inside the browser: there is no server code
and no upload. The Content Security Policy only lets the pages contact the site itself. Files, passwords and signatures
stay in the memory of the tab; only the theme and the language are written in `localStorage`.

- Passwords use the AES-256 encryption of PDF 2.0, written by [qpdf](https://github.com/qpdf/qpdf). A protected file can
  be copied and attacked offline: its safety depends on the length of the password.
- The limits on printing, copying and changing are requests that PDF readers choose to respect, not encryption.
- Blacking out rebuilds the page as a picture without the covered words. Check the result before you share it.

Changes that make a document leave the browser, words that survive under a black mark, or hidden data that stay in a file
although the studio says they were removed are all security bugs.

## Reporting a vulnerability

Do not publish details or real documents in an issue. Use **Security → Report a vulnerability** in this GitHub
repository, or write to info@vaultsemplice.com with the version, the browser, the steps to reproduce and the expected
impact, using a sample document without personal data.

## Italiano

Vault PDF Studio è un sito statico: i documenti vengono aperti, modificati e salvati nel browser, senza caricamenti. File,
password e firme restano nella memoria della scheda; nel `localStorage` finiscono solo tema e lingua. La cifratura è
l'AES-256 del formato PDF 2.0, scritta da qpdf, e la sua sicurezza dipende dalla lunghezza della password.

Per una vulnerabilità non pubblicare dettagli né documenti veri in una issue: usa **Security → Report a vulnerability**
del repository oppure scrivi a info@vaultsemplice.com, indicando versione, browser, passaggi per riprodurre e impatto, con
un documento di prova senza dati personali.
