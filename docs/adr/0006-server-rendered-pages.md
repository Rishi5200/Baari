# 0006. Server-rendered pages and plain JavaScript, no single-page app

Date: 2026-12-24 (in force since Phase 3, 2026-11-14; written down later) · Status: Accepted

## Context
Patients open one page, on a cheap phone and often a slow network, minutes after hearing about
Baari. Staff use one console page. The TV shows one board. Everything is in English and Hindi.

## Decision
Thymeleaf renders complete pages. Small plain JavaScript files keep them live with `EventSource` and
send staff actions with `fetch()`. There is no JavaScript build step. The first plan was htmx for the
staff actions; it was dropped in Phase 3 (ADR 0008), because every live page already redraws itself
from a full snapshot.

## Consequences
- Good: the token page is readable before any script runs, and the scripts are a few kilobytes.
- Good: one codebase, one language file per language, and a strict Content Security Policy.
- Bad: the scripts have no unit tests. What the server sends them is tested; the behaviour in the
  browser is checked by hand.
- Bad: a much richer console would outgrow this and deserve a framework.

## Alternatives considered
- React or another SPA: a second build, a second set of tests and more to download, for three pages.
- htmx: a good fit for forms, but the live board needs `EventSource` and a redraw anyway.
