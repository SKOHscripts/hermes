# The script of the reference may stay in a project's pipeline

Status: accepted on 2026-12-25. Issue: #28.

## Context

The reference keeps the dependencies of a project in order with a Python script that it generates and that a
scheduled pipeline of the project runs. On 2026-12-18 the owner decided that the rewrite generates nothing: native
WALL-E, one binary released with the application, replaces the script ([CI robot](../spec/ci-robot.md)). The cutover
(#28) therefore listed the replacement of the pipeline's job by the binary, and a check of the binary in the image of
that pipeline (acceptance step A1 of the [walking skeleton](../spec/skeleton.md)).

On 2026-12-25, with the first versions installed, the owner chose to keep the script in the pipeline of the project
they steer: a script kept in the project's repository can be read and changed by the people of that project, a
binary cannot. Only the application carries its engine with it.

## Decision

1. **The cutover no longer asks to replace the pipeline's job.** A project that comes from the reference may keep the
   script it deployed. It then owns it: once the reference is retired, nothing generates or updates that script, and
   it is maintained in the project's own repository.
2. **Native WALL-E stays as it is**: built, tested and released with each version, for the projects that want a
   binary in their pipeline. Freezing it, or removing the native target, was set aside: the choice of one project
   does not decide for the others, and removing the target would reopen [decision 0003](0003-technical-stack.md).
3. **HERMES still generates no script.** The four features of the reference that generate and serve it stay out of
   parity, as decided on 2026-12-18.
4. **The shadow run of the dependency run stays a check of the cutover** for a project that keeps its script
   ([CI robot](../spec/ci-robot.md), acceptance step A1): it compares what the script writes with what the engine
   writes, the one WALL-E shares with the application. It runs on any machine that reaches the tracker.

## Consequences

- **Two programs write the same managed sections** of such a project: its script, and the application when it runs
  the dependency run. They are shown equal once, by the shadow run. Nothing keeps them equal afterwards: a rule
  changed in one must be carried to the other by hand, and HERMES cannot tell that the script was changed.
- Acceptance step A1 of the walking skeleton, native WALL-E in the image of the target pipeline, is no longer a
  check of the cutover. The point it would have ticked in decision 0003 stays open until a pipeline runs the binary.
- The user page says that a project may keep its script, in "Move from the Python version".
