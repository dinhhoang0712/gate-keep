# BATCH-02 UAT Plan

## Participants and accounts

Use synthetic accounts: ACTIVE ADMIN A/B, ORGANIZER, USER, unverified USER,
and locked USER. Keep one isolated final-ADMIN scenario. Use FREE/MOCK payments
and seeded VNPAY-shaped records without contacting a provider.

## Scenarios

1. Register at lower/upper validation boundaries; verify normalized profile
   and confirmation that invalid input did not create an account.
2. Login, fail five times, observe lockout, then use approved recovery behavior.
3. Refresh a session after role change; verify new tokens reflect current role
   and old authority is rejected on protected requests.
4. Logout online and during simulated outage; verify local guest state and
   accurate server-revocation message.
5. Verify/reset email token once; replay and concurrent replay do not repeat
   credential mutation.
6. Inspect own profile and confirm only approved fields appear.
7. Admin lists 21 users across pages; non-admin receives denial; inspect size
   100 and oversized behavior.
8. Admin changes organizer role/status; verify audit and current-authority
   behavior. Attempt to remove/lock the last ACTIVE ADMIN and observe 409.
9. User/Organizer attempts admin payment lookup and is denied without data.
10. Admin performs FREE/MOCK/VNPAY-shaped read-only lookup and confirms payment
    state is unchanged and no provider action occurs.

## UAT evidence and sign-off

Record tester role, synthetic fixture IDs, build/commit, scenario result,
screenshots or sanitized API evidence, and defects. Do not include credentials,
raw tokens, or real payment data. Any scenario dependent on unresolved
WP-04/WP-08 policy is approved; execution remains NOT_RUN and is not signed off as passed.
