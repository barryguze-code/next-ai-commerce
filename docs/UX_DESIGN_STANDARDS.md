# Next AI Commerce UX and interaction standards

Next AI Commerce is a data-dense operations platform, but it must never feel like an engineering console. Every workflow must be understandable without training.

## Non-negotiable orientation rule

Whenever a user enters a multi-step process, the interface must answer these questions immediately:

1. Where am I in the process?
2. Why is this step required?
3. What information do I need now?
4. What will the platform do after I continue?
5. What remains before the process is complete?

The current step must be visually distinct. Completed steps use a clear success state. Future steps remain visible but visually secondary. A dialog title such as "Add vendor" is not sufficient by itself.

## Action and field language

- Buttons describe the outcome: "Save vendor and continue", not merely "Save".
- Required and optional fields are explicit before submission.
- Help text explains the business purpose of a field, not its database meaning.
- Technical terms, internal identifiers, encryption details, and framework errors stay out of client-facing text.
- Prerequisites are explained before the user reaches a blocker.

## Workflow continuity

- Successful prerequisite steps advance the user to the next logical action.
- The platform preserves context when moving between related dialogs or pages.
- A user must not have to rediscover what to click after completing a setup step.
- Long-running work shows progress, current activity, completed checks, and whether it is safe to leave.

## Error recovery

- Never expose Whitelabel pages, stack traces, SQL, or framework terminology.
- State what was not changed or what remains safely saved.
- Identify the affected file or record when possible.
- Tell the user exactly what to correct and where to continue.
- Log the technical exception with sufficient server-side context.

## Visual standard

- Use Apple system fonts and compact, readable controls suitable for high-volume commerce data.
- Preserve hierarchy through spacing, alignment, weight, and color rather than oversized text.
- Keep light and dark themes equally legible.
- Design desktop and mobile behavior together.
- Use marketplace, account, country, and status identity consistently.

## Table widget standard

- Every ordinary data table supports sorting from its column headings with mouse or keyboard.
- The active direction is visible and exposed through `aria-sort`.
- Large server-paginated tables sort in the database; smaller tables sort in the browser.
- Search belongs in the table toolbar and remains available on mobile.
- Workflow tables whose rows contain live forms, grouped batches, or dependent actions opt out of
  generic sorting until a workflow-safe server sort is available.

## Required review before merging a workflow

- Current step is visible.
- Prerequisite and business reason are clear.
- Required versus optional input is clear.
- Primary action states its result.
- Success advances or clearly points to the next action.
- Empty, loading, success, validation, permission, and unexpected-error states are designed.
- Keyboard, mobile, light-theme, and dark-theme behavior are considered.
- Client-facing text contains no internal implementation language.


## Product thumbnails in operational tables

Product photos use an intrinsic photographic frame inside the table's existing
bounded picture slot. Show the complete source image at its original aspect ratio:
no cropping, stretching, zooming, or added image padding. The visible frame follows
the image proportions within the slot; it must not create rectangular letterbox
bands around a differently shaped photo. Keep a white canvas behind transparent
pixels in both themes, a subtle outline, and bounded rounded corners. Whitespace
already embedded in the source image is preserved.

Keep row height, picture-slot width, action rails, image-edit controls, permission
checks, upload-label behavior, keyboard focus, and missing/broken-image placeholders
unchanged. A frame correction must not change image URLs or stored images.

The explicit `product-thumbnail-slot` adapter in
`src/main/resources/static/css/product-thumbnails.css` enrolls Orders and Available
Inventory, plus product-identified rows in Account Catalogue, Inventory Ledger,
and Receiving work. Receiving rows without a mapped product remain unchanged.
Marketplace SKUs retain their accepted intrinsic-frame implementation in
`marketplace-sku-responsive.css`. This rule does not enroll avatars, company or
marketplace logos, vendor/session/document images, galleries, or image editors.
New table consumers require explicit product-photo enrollment and rendered review.


## Currency presentation — owner and CD direction 2026-11-07

- Across all account designs, display monetary amounts with the appropriate
  currency symbol using the shared locale/currency formatter. US marketplace USD
  amounts display `$25.00`, not `USD25.00` or `USD 25.00`, consistently in tables,
  dialogs, summaries and tooltips.
- Resolve the symbol from the amount's actual currency, never the account name or
  selected marketplace alone. Vendor and warehouse charges may use another
  currency. Disambiguate mixed-currency views with symbols such as `CA$`/`A$` or
  clear existing currency context; never relabel another currency as US dollars.
- All monetary UI values display exactly two decimal places, including per-unit
  estimates. Preserve underlying calculation precision,
  negative values and unknown states. Unknown currency stays explicit, not guessed.
- This is a presentation standard: retain ISO currency codes in storage, APIs,
  calculations and existing CSV contracts. Implement through shared formatting,
  not individual page string replacements.

### Clean outside-click dismissal — owner clarification 2026-12-07

An untouched dismissible dialog or filter/people popover closes on an outside pointer click when no unsaved change or mutation is pending. Register its actual clean/pending state through the shared `NextAiDialogs.registerDismissal` contract (or `trackClean` for a captured editable-form baseline); do not blanket-close every dialog. Portalled child choosers linked by `aria-controls` count as inside. Consume the dismissal pointer/click so it cannot activate an underlying action, and restore the visible opener where appropriate. Edited or pending surfaces retain their domain save/discard/cancellation guards; closing never silently saves, discards or aborts a business mutation. Live calls and other consequential workflows remain explicitly guarded. New supported dialogs and choosers must reuse this rule rather than add independent backdrop handlers.

After a confirmed priority reorder, briefly tint the moved row and drop-target row using the existing action-soft token, fading back to their own backgrounds over one second. Never signal success before the authoritative response; reduced motion uses a temporary static cue. Keep the Priority grip and established keyboard reorder controls. In dark appearance, important Priority values use the primary text token.

Collaboration priority dragging uses the first primary mouse/pen press on row background, static content, Subject or Priority grip as its origin, with a 6px movement threshold. Below threshold, the original click action remains. Other interactive editors, People/Assigned choosers, menus and links retain their own functions. Show one blue insertion boundary above cell content only when the drop changes order; a muted trailing edge belongs only to the source row. No-op drops show no destination cue and never save. Escape, cancellation, capture loss or leaving the window clears the gesture; keyboard reorder stays available.

During a Collaboration row drag, retain a cursor-following, noninteractive visual snapshot at 90% opacity, preserving the row width and original grab offset. Keep the actual row in place until confirmed ordering, with its source cue; the valid blue insertion boundary stays above the preview. Isolate the snapshot from live controls, IDs, table initialization and accessibility, and clear it on every end/cancel path.

For account Collaboration conversations, People photo chips manage explicit in-app loop membership, separate from immutable authors and existing email recipients. Opening is read-only; immediate single-person toggles save with actual revision checks, never optimistic access changes or POST retries after an ambiguous response. Assigned to retains its separate multi-assignee and existing notification behavior. Parent task audience controls retain their own access contract. Selected state belongs inside the scoped photo chooser; displayed photo chips show names on hover without checkmark overlays.


Collaboration task creation uses the shared account choice and photo people chooser. Due date sits beside Subject. Notify inserts an @mention without changing assignees; Assign retains the @handle and selects an assignee. For new drafts, the first explicit Assign replaces only automatic Me, later choices add, and clearing the selection restores eligible Me. Draft assignments persist only on Create; existing tasks use confirmed assignment updates. Filters reuse the chooser appearance without changing membership. Keep the Send keyboard hint in its tooltip. Attachment/link indicators expose only viewer-visible evidence.

Collaboration people-filter triggers are established in initial markup and updated in place. Keep Assigned to and Participants beside Search, before the standard tools. Each chooser stages checks until Done; Escape/outside cancels. The top-right account/store selector owns scope, reflected beside All active / @Me / My private notes / Closed; Record type remains in advanced Filters. Account scope must not retain an independent hidden restriction. A single selected assignee shows that person’s saved priorities; All/multiple show the viewer’s actual priorities. Choosing another assignee from @Me switches to All active only on Done. Label the column with its priority owner. Only server-authorized account Admins may reorder another person’s shared work; retain read-only ranks without drag controls elsewhere. Preserve hidden queue slots and log another-person priority changes as conversation activity without email. Private notes and Closed remain unranked.
