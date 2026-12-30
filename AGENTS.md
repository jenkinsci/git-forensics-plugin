# Guidelines for Coding Agents

These guidelines are for coding agents and for everybody who contributes code to the Jenkins Git Forensics plugin.
See [CONTRIBUTING.md](CONTRIBUTING.md) for the contribution process.

## Project Structure

- `plugin`: the Jenkins plugin with its unit and integration tests (`*Test`, `*ITest`).
- `ui-tests`: UI tests that run in a browser.
- `README.md`: the user documentation. Update it if a change is visible to users.

This plugin implements the extension points of the [forensics-api](https://github.com/jenkinsci/forensics-api-plugin) plugin for Git. The general model classes and views are developed there.

## Build and Tests

The build requires JDK 21 or newer. Use the Maven wrapper in the root folder of the repository:

- Run selected tests: `./mvnw -B -ntp -pl plugin -Dtest='GitBlamerTest' test`
- Format the sources: `./mvnw -B -ntp -pl plugin spotless:apply`
- Run the static analysis without tests: `./mvnw -B -ntp -pl plugin -DskipTests -DskipITs verify`
- Run everything, including the slow integration tests: `./mvnw -B -ntp -pl plugin verify`

Before you create a pull request, format the sources, and run the static analysis and the tests that are affected by your change.
New violations of Checkstyle, PMD, or SpotBugs break the build.
Fix a violation rather than suppressing it. If a suppression is unavoidable, then suppress only the rule that is actually reported.

## Code Conventions

Some of the existing code does not follow all of these conventions yet.
Apply them to new and changed code, but do not mix unrelated cleanups into a pull request.

- Do not use or return `null`. Use `Optional` or the null object pattern instead. Exceptions are APIs of Jenkins that require `null`.
- If a method has JavaDoc, then document all parameters, the return value, and the exceptions. Methods without JavaDoc are fine.
- Builds of previous plugin versions must remain readable: keep serialized classes compatible.
- Keep changes small and focused. Do not add abstractions or conversions that no caller needs.

## Test Conventions

- Provide tests for each change. A bug fix needs a test that fails without the fix.
- Do not use instance fields in test classes. Use local variables, helper methods, and method parameters, e.g., `@TempDir final Path directory`. Constants are fine.
- Use the generated assertions in `io.jenkins.plugins.forensics.git.assertions.Assertions` rather than those of AssertJ. This class also provides the methods of AssertJ, e.g., `assertThatThrownBy`. Use `io.jenkins.plugins.forensics.assertions.Assertions` for the classes of the Forensics API.
- Prefer the generated assertions for properties: `assertThat(fileBlame).hasFileName("file")` instead of `assertThat(fileBlame.getFileName()).isEqualTo("file")`.
- Do not use reflection to access internals. If required, provide a package-private constructor or method annotated with `@VisibleForTesting`.
- Reference GitHub issues with the complete URL: `@Issue("https://github.com/jenkinsci/git-forensics-plugin/issues/<number>")`.

## Commits and Pull Requests

- Create a feature branch that is based on `main`.
- Use at most 72 characters in each line of a commit message.
- Describe what has been changed and why, and reference the related issue.
- State in the pull request which tests you actually ran.
- The author of a pull request is responsible for its content, also if it has been created with the help of an AI tool. Review and understand the changes before you submit them.
- Do not report security vulnerabilities in public issues or pull requests. Follow the [process of the Jenkins project](https://www.jenkins.io/security/reporting/) instead.
