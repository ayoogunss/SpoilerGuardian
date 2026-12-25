# Working on SpoilerGuardian

Read README.md and docs/PROJECT_PLAN.md first. The plan tracks the current checkpoint, decisions, pending work and verification. Update it after each milestone and keep README setup instructions runnable.

## Collaboration

- Work one agreed checkpoint at a time. Wait for the student's confirmation before advancing phases. Give them a chance to implement important logic.
- Explain file changes and trade-offs in plain language. Run relevant tests before marking work complete. Report failures, open issues, interview takeaways, a suggested commit and the next step.
- The student authorized frequent commits and pushes of verified milestones to the current feature branch. Ask before incurring cloud costs or making destructive changes. Never commit credentials, private keys or tokens. Use placeholders in .env.example.
- Verify local tools and official compatibility guidance before pinning stable dependencies. Avoid extra infrastructure without a demonstrated need.

## Git workflow

- Start each day's feature on its own descriptive branch from up-to-date `main`. Check the current branch before editing and resume an existing feature branch when appropriate.
- Make focused commits. Review the diff and run relevant tests before opening a pull request into `main`. Include the purpose, changes and verification results in the pull request.
- Push focused, verified milestones as they are completed. Get separate approval before opening a pull request or merging. Start the next feature from the merged `main`.

## Engineering conventions

- Use a Java 21 Spring Boot modular monolith under backend/src/main/java/com/spoilerguardian. Group by domain. Controllers handle HTTP and DTOs, services own business rules and transactions, repositories handle persistence. Keep JPA entities internal.
- Use Flyway migrations, database constraints and schema validation. Never rely on automatic schema updates in production. Test PostgreSQL-specific behavior against PostgreSQL.
- Keep React and TypeScript under frontend. Use accessible controls, responsive layouts and explicit loading, empty, success and error states.
- Enforce ownership and spoiler checks on the server for every delivery path. Use authenticated identity, never a client-supplied owner. Protect uncertain content by default. Recheck edits. Keep private content out of shared caches, logs and broadcasts.
- Add regression tests for denied and allowed access. Inspect actual response bodies and messages for leaks. Report only measured results with reproducible conditions.
