# Item 29 — retired coach

The AI fitness coach, model prompts, server model calls, purchases, subscription-status and billing-portal endpoints, Stripe runtime dependency, and coach secrets on account deletion have been removed from source. Android, web and Wear OS contain no AI coach UI or client. Nutrition lookup and on-device OCR remain; neither is the removed coach.

Account deletion still erases any retired account-specific billing/quota documents. It does not call Stripe. No live data, subscriptions, secrets or deployed functions were changed.

At the next manual deployment, explicitly remove both previously deployed callables (`fitnessAiCoach` and `fitnessAiBilling`); merely updating another function does not remove them. The project owner should retire the associated model/Stripe credentials and configuration after confirming they are unused. If any external subscriptions exist, retiring source code does not cancel them: resolve them in Stripe before retiring that account. No agent should query or change live billing to do this.

Historical bug-report descriptions remain marked as history, not current features. Generated backend references omit the retired modules.
