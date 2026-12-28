# Vault PDF Studio

[English](README.md) · [Italiano](README.it.md)

Free PDF tools, with public source code, that run entirely in the browser. Your documents are not uploaded: they are
opened, changed and saved on your device.

**App:** https://pdf-studio.vaultsemplice.com/

![Vault PDF Studio](public/img/studio-en.webp)

## Download

- [Latest release](https://github.com/diegobruvhrpiugvjrigjtibjte/vault-pdf-studio/releases/latest): a zip of the ready-to-serve site, with its SHA-256
- [Source code ZIP](https://github.com/diegobruvhrpiugvjrigjtibjte/vault-pdf-studio/archive/refs/heads/main.zip)

## Features

All the tools work on the same document: open the files once, do everything, save at the end.

- **Pages**: join PDFs and pictures, drag to reorder, rotate, duplicate, delete, add blank pages, reverse the order, alternate two files scanned one side at a time
- **Split**: one file for each page, every so many pages, by ranges, the selected pages or by size, for example 5 MB at most
- **Edit the text**: click on a paragraph and write, with the font of the PDF; the lines are arranged again. Move or delete a text, find and replace on every page. The old words are taken out of the file
- **Sign and draw**: new text, signature drawn, written or taken from a photo, pictures, links, highlighter, pen, lines, arrows, frames, ovals, ticks, date
- **Page numbers, heading and watermark**
- **Hidden data**: shows author, company, dates, programs, place of the photos, comments, attached files, scripts and earlier versions of the text, and leaves them out when saving
- **Black out**: by hand, by word or by kind of data (emails, phone numbers, IBAN, Italian tax codes, payment cards)
- **Password**: AES-256 encryption, limits on printing, copying and changing; removes a password you know
- **Compress**, **convert** to JPG, PNG or text, change the **paper size** or put more pages on a sheet
- Undo and redo, right-button menus, keyboard shortcuts, English and Italian, light and dark theme
- No account, no tracking, no files loaded from other sites

## A black rectangle is not enough

Many programs draw a box over the words and leave them in the file, where anyone can select and copy them. Here the page
is rebuilt as a picture without those words, so there is nothing left under the mark. The studio also looks for words
that someone covered with a rectangle in another program.

![Hidden data](public/img/hidden-en.webp)

A page that has been blacked out no longer has text to select or search. The search for personal data helps, but it can
miss something: read the document before you share it.

## Limits

- 300 MB for each file and 3000 pages in all; the real limit is the memory of the device
- The signature is a picture, not a digital signature with a certificate. Saving a file that already has a digital signature makes that signature invalid
- A PDF often contains only the letters it uses: a word with a missing letter gets a similar standard font, and the studio says so. Editing a paragraph does not move the rest of the page
- Text inside scans, pictures and form fields cannot be rewritten (no OCR)
- A forgotten password cannot be recovered
- The limits on printing and copying are respected by most readers, but they are not encryption
- Tested in Chrome on a computer. Not yet tested on a real phone, nor in Firefox and Safari

## Check it yourself

Open the studio, press F12 and look at the Network tab while you work: your document does not leave. The site also
forbids its own pages from contacting other sites, with a Content Security Policy (`public/_headers`).

## Run it locally

The site is static: no build step. Requirements: Node.js 20 or later.

```bash
npm run check   # every file the pages load exists, no private data in the site
npm test        # pages, hidden data, passwords, marks, forms: the tests look inside the saved files
npm run dev     # local preview with wrangler (downloaded by npx)
```

Any static server works too, for example `python -m http.server --directory public`.

## Structure

```text
public/
  index.html             Introduction
  app/                   The studio
  guide/, privacy/       Guide and privacy page
  core.js                Page ranges, positions, search for personal data, ZIP files
  blocks.js, metrics.js  Lines and paragraphs of a page, new lines when the text changes
  textedit.js            Takes the old letters out of the PDF and writes the new ones
  engine.js              Writes the PDF: pages, marks, hidden data, password
  worker.js              Runs the engine in a separate process, closed after every job
  icons.js, pdf.css      Icons and styles
  vs-kit.css, vs-kit.js  Shared look of the Vault Semplice project sites (theme, language, footer)
  vendor/                Libraries, with their licences
tests/                   Node tests, with generated sample documents
scripts/check.mjs        Static checks
wrangler.jsonc           Cloudflare Worker with static assets
```

Libraries, all served from this site: [qpdf](https://github.com/qpdf/qpdf) compiled to WebAssembly (Apache 2.0),
[pdf-lib](https://github.com/cantoo-scribe/pdf-lib) in the Cantoo version (MIT), [PDF.js](https://github.com/mozilla/pdf.js)
(Apache 2.0) and icons from Font Awesome Free (CC BY 4.0).

## Documents

- [Changelog](CHANGELOG.md)
- [Contributing](CONTRIBUTING.md)
- [Security policy](SECURITY.md)
- [License](LICENSE), [additional permissions](PERMISSIONS.md), [commercial license](COMMERCIAL.md)

## License

Copyright 2026 Diego Lacarbonara. The code is public but it is not open source: it is released under the [PolyForm Noncommercial License 1.0.0](LICENSE), like Vault Semplice, with [additional permissions](PERMISSIONS.md). The site pdf-studio.vaultsemplice.com is free for everyone, also for work, and your documents are yours. Anyone may read and test the code. Putting the code in a product or service that makes money needs a [commercial license](COMMERCIAL.md). By sending a contribution you agree that Diego Lacarbonara may distribute it under the license of this repository and under commercial licenses.

Part of the [Vault Semplice](https://vaultsemplice.com/progetti) projects.
