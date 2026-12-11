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

Ishmael's Roseate Desire passive 2080211 applies PinkRibbon_Ishmael on Clash
Win. The English leaf names that exact token; the Japanese and Korean leaves
agree on the trigger and amount. PinkRibbon and PinkRibbon_Ishmael have the
same localized name but different mechanics. Restore only the exact passive
description with its full original/translation fingerprints, never the shared
name globally. The existing target keyword owns the tooltip, including its
coin-count and turn-end Bind behavior.
