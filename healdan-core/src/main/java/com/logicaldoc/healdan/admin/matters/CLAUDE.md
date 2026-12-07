# admin.matters (healdan-core)

New Matter's check.

- `MatterAdmin.check(Draft, actor)` (`admin.matters`, `POST /v1/admin/matters/check`) says what `MatterService.create` would refuse in New Matter's form, every `Draft` member nullable, each code looked for only once its members are given (`MatterCheck.CODES` order), with `MatterService`'s and `MatterNumbering.checkAvailable`'s own checks and sentences, P1 per template folder top down (`PermissionRules.prospective` against `AclMath.effective(parent)`, aliases skipped as the copy skips them) and P2 on the workspace's ACL as the create makes it (`AclMath.effective(template)` plus the owner's own group with every permission, through `PermissionRules.p2Failures`, which `checkP2` uses). It writes nothing; admins only. `IndexCounts.failedIn` and `PreviewJobs.countGivenUpIn` count a matter's (`GET /v1/admin/matters/{id}`).
