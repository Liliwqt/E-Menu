# E-Menu ordering UX · Android and iOS Compose

A customer should be able to tell **what changed, what it costs and what happens next** even with animation off. These are design recommendations, not results from testing E-Menu. WCAG is used here as a web benchmark, not a native conformance claim.

## Findings and guidance

- **Memory and review.** [W3C cognitive accessibility guidance](https://www.w3.org/TR/coga-usable/#do-not-rely-on-users-calculations-or-memorizing-information-pattern) advises against requiring recall or mental arithmetic. [DWP’s service team](https://dwpdigital.blog.gov.uk/2016/07/08/a-live-service-is-not-the-end-of-the-story/) observed applicants going back through a form before submission and introduced an editable summary. This was a benefits service, not a menu study.
- **Motion and feedback.** [Apple HIG: Motion](https://developer.apple.com/design/human-interface-guidelines/motion) recommends purposeful, optional motion. [WCAG 2.3.3 (AAA)](https://www.w3.org/WAI/WCAG22/Understanding/animation-from-interactions.html) requires that nonessential motion triggered by interaction can be disabled. [WCAG 4.1.3 (AA)](https://www.w3.org/WAI/WCAG22/Understanding/status-messages.html) illustrates announcing a changed cart count with context, without moving focus.
- **Theme and controls.** [Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3?hl=en) pairs roles such as `primary` and `onPrimary` in light and dark schemes. [WCAG 1.4.3 (AA)](https://www.w3.org/WAI/WCAG22/Understanding/contrast-minimum.html) sets 4.5:1 for ordinary text and 3:1 for large text, with exceptions. [Android Compose](https://developer.android.com/develop/ui/compose/accessibility/api-defaults?hl=en) recommends at least 48 × 48 dp touch targets. [Apple HIG: Accessibility](https://developer.apple.com/design/human-interface-guidelines/accessibility) lists 44 × 44 pt as the iOS **default** control size, not the minimum.

## Apply to ordering

1. **Choose.** Keep item name, price and availability together. Mark the chosen size with a check and selected semantics, not tint alone. Show the resulting price and quantity beside Add. Explain a disabled increment where the customer reaches the limit.
2. **Add and edit.** Update count and total immediately. Try a brief tint transition on the changed control, not a bouncing cart or moving list. Skip the effect with reduced motion. Keep the stepper still under repeated taps. Announce “Cart, 3 items” once per settled change rather than reading each intermediate value.
3. **Review.** Repeat size, quantity, unit price and subtotal together. Allow corrections before submission. Distinguish “Checking order status” from “Order received” and from payment confirmation. Never let animation completion imply success.
4. **Theme.** Use neutral surfaces, one accent for the primary action and explicit text for errors and sold-out items. Match foreground and background roles in both appearances. Measure the actual rendered pairs, including the selected state.

## Checks to run

On Android and iPhone, try two sizes of the same item, change one quickly, then review the total. Repeat in light and dark modes, with large text on a narrow screen, motion disabled, and TalkBack or VoiceOver. Check that labels wrap, adjacent targets do not overlap, focus stays predictable, and the keyboard does not cover the next action. Ask a customer to identify the chosen size, amount due and order status without going back.
