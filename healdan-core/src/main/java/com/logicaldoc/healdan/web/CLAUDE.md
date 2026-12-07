# web (healdan-core)

The retired GWT login routes and the login landing filter.

- **The GWT login page's routes** `/pswrecovery`, `/login/login`, `/login/security` and `/login/info` answer `404` from `RetiredSignInRoutesFilter` (`web` package, `@WebFilter`, no body, nothing logged above debug). `j_spring_security_check` stays until GWT retires, as Spring Security answers it before any filter of Healdan's. `LoginLandingFilter` still sets the `RequestedUrl` (and a signed-out old link's path) as before, then always redirects to `/signin/`, passing on `signin` only when it's a short code (`CODE`).
