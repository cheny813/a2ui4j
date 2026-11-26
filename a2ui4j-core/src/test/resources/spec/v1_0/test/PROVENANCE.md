# Test Asset Provenance

The files in this directory are verbatim copies of the official A2UI v1.0
conformance test assets, taken from the upstream repository
(`https://github.com/a2ui/a2ui`, specification/v1_0/test) at upstream commit
`524e4ea7a`.

- `cases/*.json` — conformance suites: each file names a target schema, an
  optional catalog, and a list of `{description, valid, data}` cases.
- `testing_catalog.json` — catalog used by the suites that exercise
  catalog-driven validation.
- `../json/catalog_definition.json`, `../json/agent_capabilities.json` —
  official schemas referenced by some suites and not already bundled in the
  main resources.

Files are byte-identical to the upstream sources. The conformance test
(`io.a2ui4j.core.conformance.OfficialConformanceTest`) replays every case
against the corresponding official schema and asserts the upstream
`valid` expectation, mirroring the semantics of the upstream
`run_tests.py` runner (pure JSON Schema validation with a catalog alias).
