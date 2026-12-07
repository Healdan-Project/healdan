# admin.index (healdan-core tests)

The Search Index's and reindex's test seams and layout.

- The Search Index's and reindex's seams are in `healdan-core`'s test-jar too. `ReindexTestHooks` sets the worker's `indexing`, `index`, `batch` and `threads` seams (one thread makes a test's order fixed), and `reset()` puts them back; `IndexTestHooks` sets Try Again's index and the kept counts, and `reset()` puts Try Again's back. `AbstractReindexTestCase` (on `AbstractHealdanTestCase`) is the reindex tests' layout: Store Client Work with matters 1001.1 and 1001.2, Store Firm with 1002.1, an empty index, the seams put back after each test. `JobsTestHooks.instead(task)` puts a task in place of CE's of the same name (`HeldTask(String name)`, as a held Indexer), and `IndexHistory`'s `scan` and `sent` are seams on the bean, which `IndexHistoryTest` uses to check every statement's bound under a custom and a `force_generic_plan` plan, as `AuditFeedTest` does.
