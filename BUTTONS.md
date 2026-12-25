# FileSpace — Buttons & Controls

Step 1 spec, 2026-12-25. Tokens from DESIGN.md. Every interactive element:
min touch target **48×48dp** (visual may be smaller, hit area is not),
visible pressed state (ripple + container shift), disabled state (38%
content opacity, no ripple, still TalkBack-discoverable with reason where
useful), focus ring 2dp primary offset 2dp (keyboard/D-pad), loading state
where the action is async (spinner replaces leading icon, label stays,
button disabled against double-tap).

## 1. Button types

| Type | Use | Spec |
|---|---|---|
| Filled (primary) | One main action per screen/dialog | Height 48dp (40dp compact in sheets), radius full, padding 24dp horiz, labelLarge, bg primary, text onPrimary; pressed: primaryContainer-shift overlay 12%; disabled: surfaceVariant bg |
| Tonal | Secondary emphasis (Add account, Paste) | bg primaryContainer, text onPrimaryContainer, else as filled |
| Outlined | Alternative action (Cancel in dialogs is text; outlined for choices) | 1dp outline, text primary, bg transparent |
| Text | Dialog dismiss, inline actions | text primary, padding 12dp, height 48 hit area |
| Destructive filled | Delete permanently, revoke, remove account | bg error, text onError; always paired with cancel; never default-focused |
| Destructive text | Delete in menus/sheets | text error + delete icon; confirm still required |
| Icon button | Top bar, row overflow, player | 48dp hit, 24dp glyph, onSurfaceVariant; selected: primaryContainer bg circle 40dp + primary glyph |
| FAB | New (folder/file/upload) in Files/Cloud | 56dp, radius xl 20dp, bg primary, icon onPrimary, label variant "New" extended on expanded widths; hides on scroll-down in long lists, returns on scroll-up; never covers last row (list bottom padding 88dp) |
| Extended FAB / split | Dual-pane copy-to-other-pane | Tonal, icon + label, appears only in selection/dual-pane context |

## 2. Selection & toggle controls

- Checkbox: 24dp visual in 48dp target; checked bg primary, check onPrimary;
  indeterminate for partial folder selection; appears on rows in selection
  mode replacing thumbnail with animated flip (120ms).
- Switch: M3 switch, on=primary track; label + description rows, whole row
  toggles; state text (On/Off) available to TalkBack.
- Radio: single-choice lists (theme, sort); whole row target 56dp.
- Chips: filter/sort chips height 36dp visual / 48 hit, radius full,
  selected primaryContainer + check icon; assist chips for actions
  (Share, Rename) in properties; input chips for search filters with ×.
- Segmented button: view mode (List/Grid/Details), sync direction;
  40dp height, selected primaryContainer.
- Slider: thumbnail size, age threshold, player seek (seek: 48dp hit height,
  thumb 20dp, buffered track shown); value label while dragging.

## 3. Navigation controls

- Bottom navigation (compact): 5 destinations, height 64dp + nav inset,
  icon 24 + labelSmall, selected pill primaryContainer 64×32, badge for
  Transfers count (tertiary bg, onTertiary text, max "99+").
- Navigation rail (medium/expanded portrait, landscape phone): 80dp wide,
  same items + FAB on top; expanded ≥1240dp may use labelled rail 256dp.
- Top app bar: 64dp, title titleLarge (folder name, ellipsized), actions:
  Search, Transfers (badge), overflow; selection mode replaces bar:
  close ×, "N selected · size", actions (share/copy/move/delete/overflow)
  — destructive never first.
- Breadcrumbs: horizontally scrollable chips row 40dp; current crumb filled
  tonal, ancestors text buttons with chevron separators; long-press crumb =
  copy path.
- Tabs (folder tabs, LOCAL-012): scrollable tab row 48dp, close × 48dp hit,
  "+" new tab; active indicator 3dp primary.
- Back: system/predictive back primary; in-app up affordance in top bar on
  pushed screens. One back = one step (selection → clear; sheet → close;
  folder → parent; tab root → previous tab/Home; double-back to exit only
  at Home root, with toast-free snackbar hint first time).

## 4. Sheets, dialogs, menus

- Action sheet (bottom): drag handle, title = item name + meta, action rows
  56dp icon+label, destructive last separated by divider, disabled actions
  show reason subtext (e.g. "Trash not supported by this provider").
- Dialogs: radius lg 20dp, title headlineSmall, body bodyMedium, actions
  right-aligned text buttons (Cancel + verb), destructive verb in error.
  Conflict dialog adds per-file preview + Apply to all checkbox.
- Menus: radius md, rows 48dp, icons 20dp; checkmark for current sort/view.
- Snackbar: inverse surface, one action max (Undo for trash/delete-where-
  restorable, View for transfer complete), 4–10s, above bottom bar/FAB.
- Progress controls: linear 4dp track surfaceVariant, fill primary
  (tertiary for transfers), pause/cancel icon buttons 48dp; circular 40dp
  for scan with % label.

## 5. Labels & semantics

Every icon-only control has a content description ("Search", "Transfers,
3 active", "More actions for report.pdf"). Buttons use verbs ("Delete 3
files", not "OK"). Loading buttons announce "Working". Disabled-with-reason
controls expose the reason to TalkBack. No control relies on colour alone.
