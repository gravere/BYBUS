# Player passive keyword proof

A translated description may retain the name of an effect but omit the
game's keyword token. Passives.json and Passive_Ego.json already produce
typed player-passive description leaves. A missing token on these leaves can
affect both the fresh resource merge and a later read of a cached Chinese model.

The old proof intentionally declines ambiguous plaintext. It can also decline
valid cases when the status is not in its list, appears as a condition rather
than a numeric application, or appears as a leading status tag in just one
locale. Do not solve those omissions by matching translated words globally
or making the generic checks less strict.

## Review new recipes by effect and clause

1. Pair the unchanged player-passive ID and field with the released Chinese
   resource and all three original locale resources for the same game build.
   Require a unique pair per table and locale. Never use a screenshot alone
   as source provenance.
2. Identify the canonical effect in the game's buff/keyword tables. For
   an applied effect, require an explicit canonical token in one locale and
   agreement across the other locales on effect, direction and amount. For a
   counter reference, require the same counter role in every locale; a
   comparison of one's own counter is not an application to a target.
3. Check the same numerical facts, targets and effect occurrences. Assess only
   complete, non-overlapping plain-text spans with the expected role, and
   preserve every existing token and delimiter. Reject ambiguous competing
   effects, mismatched counts, foreign IDs or role/target reversals. A heuristic
   screen suggests recipes; it cannot approve them.
4. Record the typed scope, SHA-256 of the full released field, the accepted
   full original field fingerprints and the exact character spans. Replay both
   compilation and live source validation. Check old results are unchanged;
   check wrong IDs, fields, altered text and conflicting originals are rejected.
   Rebuild the compiled index and live catalogue when recipes change.

The corroborated player cases include all-damage-up applications, extra Bleed
potency on critical hits, and repeated Tremor Count references. Laceration
is not the same as Bleeding, even if their translated names coincide.
AttackDmgUp is not a damage-type-specific or offense-level effect. An
existing DefenseUp or Breath token stays distinct from a counter or added
effect in the same sentence. Counter-only proof does not cover mixed Count/Potency. For Unstable Power
Output the full three-locale clause proves three distinct roles: self
Tremor Count threshold, added enemy Tremor Potency, and added enemy Tremor
Count. All three spans refer to the same canonical Vibration effect, not
Tremor Burst. Preserve the threshold, shared increment, actors and
punctuation; changed source or target text invalidates the recipe. No
renderer, dispatch action or globally translated label is changed.

Molar Office Yi Sang's combat and support passives and Molar Office Outis's
combat passive describe triggering Tremor Burst on the enemy. Link that
operation to VibrationExplosion, not Vibration, and retain the two existing
DefenseDown applications and their distinct turn conditions. The same action
is explicitly tagged in Yi Sang's English source and plain in the Japanese
and Korean equivalents; Outis uses the identical named operation in all three.
Molar Boatworks Fixer Sinclair's support passive instead increases Tremor
Potency and links to Vibration. These are exact role-checked clauses, not an
expansion of generic plaintext matching.
Molar Boatworks Fixer Ishmael's combat passive keeps the existing Tremor
condition and links the added Sinking Count. Her support passive links both
the Tremor Count application condition and the added Sinking Count. The
English wording and the original keyword tables distinguish these two effects.

## Current source glossary and whole-package proof

`SourceKeywordLinks` now reconstructs metadata from the current original
glossary before consulting the historical frozen recipes above. The repair is
bound to the resource table, typed record, exact display field, actual original
bytes and raw released translation. An unrelated record with the same Chinese
sentence cannot supply evidence. Plain original terms are matched longest
first; tags, existing tokens, `noparse` and English word boundaries are kept.
Japanese names identical to Chinese remain valid glossary records.

An authored canonical ID or unique current-source glossary name identifies a
link independently of translated number grammar. Only a complete legacy-marked
Chinese name is changed to that ID. Quantities, conditions, targets, punctuation
and styles are not rewritten. A translation can repeat a name that the original
mentions once; link metadata does not impose the source language's word count.
Numerical/semantic correctness of the translation is a separate audit concern,
not inferred from the presence of a valid link.

When two real effects share a localized name, the same typed leaf in another
locale must supply an unambiguous canonical ID. Conflicting generations and
competing IDs decline the repair. This weaker, borrowed evidence retains the
amount and trigger checks. A concrete status is distinguished from an old
generic help entry; two concrete statuses are never selected by load order.
An obsolete spelling absent from one locale's glossary requires agreement from
two independently resolved originals of that exact field. The current locale
must not contain a dissenting canonical ID; the released label must be unique
and marked. This remains borrowed evidence and retains the semantic checks.
Original-name matching respects word boundaries and Asian noun compounds;
the generic damage noun inside a qualified damage name is not a separate ID.
Japanese grammatical amount suffixes remain valid boundaries.
The redundant `</color>` found in the original game's sprite/link form is
accepted only when sprite and link IDs agree.

Roseate Desire 2080211 is now covered by this pipeline instead of a dedicated
fingerprint row. Its English leaf identifies `PinkRibbon_Ishmael`; the other
locales share that exact passive/field and corroborate the amount and trigger.
`PinkRibbon` remains a different effect, despite the identical localized name.

Typed passive ownership now follows the passive resource families, including
enemy, abnormality, assist and split tables. The renderer still requires the
verified `TextData_Passive` class and a matching released model entry. Numeric
IDs alone, unrelated UI tables and duplicate conflicting model fields do not
authorize a repair. The old player-specific semantic recipes remain restricted
to their original domains.

The live loader reads bounded original tables only when a status resource is
requested; it does not scan the game tree or contact a server. It checks the
requested body against the selected source tree before reading glossary/sibling
evidence. Missing or changing sources retain the existing fallback. Fresh
proofs are kept under both an entry limit and a four-MiB accounting budget;
eviction cannot turn an unproved field into a proved one.

The glossary includes every `Bufs` and `BattleKeywords` family partition in the
verified release, not only the two base tables. Parsed names are cached for the
loader's immutable release snapshot. Missing original files can be retried at
most once per ten seconds while resources are downloading; existing files are
not reread for every skill table. Each canonical ID retains its own direct or
borrowed provenance, so an ambiguous name cannot suppress independent, directly
proved keywords in the same paragraph. Unmarked Chinese prose is not silently
treated as a keyword, even if it resembles a glossary label.

The compiled proof is also tied to the exact raw released field. No enriched
skill/passive/gift sentence is registered as a global Chinese replacement.
Use the whole-package checks in [translation-package-audit.md](translation-package-audit.md)
when updating this policy, including source metadata preservation and fresh
proof retention. A successful audit does not certify every tooltip interaction
or layout on a device.
