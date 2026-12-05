# Contributing

Want help contributing? Join the [Discord](https://discord.gg/BFDWmPfmXg)!

## Code Contributions

We patch Lunar's websocket RPC stubs (`com.lunarclient.websocket.*Service.Stub`) instead of its client code, since
everything under `com.moonsworth.lunar` is obfuscated and changes between builds. The patch has no loader entry points
or mod metadata: the [Prometheus loader](https://github.com/prometheusreengineering/prometheus-minecraft) adds the jar
to the game's class path, registers `prometheus.lunar.mixins.json` and calls
[`PrometheusLunar`](src/main/java/ing/prometheusreengineer/minecraft/lunar/PrometheusLunar.java) (declared in
`META-INF/services`), which must never touch Lunar's classes.

Please use [Conventional Commits](https://www.conventionalcommits.org/en/v1.0.0/) in your pull request titles.

### AI

The use of AI-generated code is allowed so long as
 - It is used alongside human-generated code (fully vibe-coded PRs are not allowed)
 - You are the one creating and discussing the PR. We do not want to talk to your agent.
 - You are able to explain the code your agent has written as if you wrote it.
