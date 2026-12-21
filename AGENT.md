Do not write tests for functions or code that has cccc cognitive complexity less than or equal to 5, unless they contain regular expressions, using https://github.com/moznion/cccc

## Using cccc locally

`cccc` is installed locally in this repository: `bin/cccc` (prebuilt binary from
[GitHub Releases](https://github.com/moznion/cccc/releases), v1.10.2, `x86_64-unknown-linux-musl`;
`bin/` is git-ignored — reinstall the same way on another machine).

```bash
./bin/cccc frontend/src --format table                 # per-function cognitive + cyclomatic
./bin/cccc backend/src/main/java --format table
```

The `Cognitive` column is the value the rule above refers to: > 5 → tests required; ≤ 5 → tests only if
the function contains a regex.
