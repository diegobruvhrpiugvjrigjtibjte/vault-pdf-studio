# Contributing

Thank you for your interest in Vault PDF Studio. ([Italiano](#italiano))

## Local development

1. Install Node.js 20 or later.
2. Run `npm run check` for the static checks and `npm test` for the tests of the engine.
3. Start the preview with `npm run dev`, or serve `public/` with any static server.

There is no build step: edit the files in `public/` directly.

## Pull requests

- Keep all the work on documents in the browser: no uploads, trackers, accounts or files loaded from other sites.
- What the studio says it removed must really be missing from the saved file: add a test that looks inside the file.
- Check the result on a computer and on a phone, in English and Italian.
- Never add real documents to the tests: use generated samples.
- Describe the behaviour, the reason and the tests you ran.

For security bugs follow [SECURITY.md](SECURITY.md) and do not post details in a public issue.

## Italiano

1. Installa Node.js 20 o successivo.
2. `npm run check` per i controlli statici e `npm test` per le prove del motore.
3. `npm run dev` per l'anteprima, oppure servi `public/` con un server statico qualsiasi.

Non c'è niente da compilare: si modificano direttamente i file in `public/`. I documenti devono restare nel browser, e
quello che lo studio dichiara di aver eliminato deve mancare davvero dal file salvato: aggiungi una prova che ci guardi
dentro. Non usare documenti veri nelle prove.
