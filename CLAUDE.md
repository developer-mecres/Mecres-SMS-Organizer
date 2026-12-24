
## Primary action always visible (owner design rule, 2026-12-23, all Mecres products)

On every screen, dialog and window size, the primary call to action must be visible without scrolling: pin it and let the content above it scroll. Check it on small screens and large text before showing or shipping UI.

## Code generation criteria (owner rule, 2026-12-24, every app and project)

All code generated for any app must meet every point below before it is called done:

1. **Major workflows:** they work, and comprehensive test cases cover them.
2. **Edge cases:** they are handled, and comprehensive test cases cover them.
3. **Efficiency:** performance and resource use are taken care of (no CPU hogging), and comprehensive test cases cover them.
4. **Concurrency:** no race conditions and no deadlocks in the generated code.
5. **Thread-safe modules:** always build modules thread-safe, with deadlock detection and remedy that brings a stuck module back to working order.
6. **Security:** no human or bot attacker can exploit the code in any way.
7. **Modularity and docs:** code is always very modular and well documented.
8. **Sentry:** always integrated and working. A try/catch must never stop an exception from showing up in Sentry: report what you catch. Have test cases for this that do not pollute Sentry: delete the test events or mark them test/dev/internal so they stay off the main dashboards.
9. **PostHog:** the product's PostHog works and sends its analytics events. Have test cases for this that do not pollute PostHog: delete the test events or mark them test/dev/internal so they stay off the main dashboards.
10. **Owner's own devices:** an app running on the owner's test Android device or local PC/Mac must never show up as a real user. Mark its events internal/dev/testing in both PostHog and Sentry.
