# Resume tokens that name their wiki

Date: 2027-01-01. Status: approved by the owner on 2027-01-01. The first of four pieces the owner chose on 2027-01-01 from [the response-metadata design](2026-12-24-response-metadata-design.md) ("The query engine's resume token names its wiki") and its known gaps. The others get designs of their own, in this order: id reads outside selections; users, timestamps and tags in the link graph; answer keys of modules without a binding.

## Intent

A `Continuation` can be stored and given to another `Wiki` later, to go on where a read stopped. Given to a `Wiki` of another wiki, it must fail, not go on in the wrong list.

Today nothing checks it. `wiki.query`'s pagers add only the place in the page set (`mediawiki4s-batch`), and `wiki.pager` hands out the server's `continue` object as it is. `mwx`'s own token has the check already, by a digest of the read.

## What changes

1. **A reserved key `mediawiki4s-wiki`** in every continuation that a pager of a `Wiki` hands out: those of `wiki.query` (`pages`, `batches`, `collect`, `fragments`) and both forms of `wiki.pager`. Its value is the wiki's API address. Like `mediawiki4s-batch` it is never sent.
2. **The check, on each step:** a continuation whose address is not this wiki's fails inside `F` with `IllegalArgumentException`, as a malformed position does, before a request is sent. The message names both addresses.
3. **The address is compared in one spelling:** scheme and host in lower case, without a default port, a fragment or user info. `mwx`'s `ResumeToken.canonical` has this rule; it moves to `core`, and `mwx` uses it from there.
4. **A continuation without the key is taken as today** (my call). The server's own `continue` object, read by hand from a raw answer, has none.
5. **`mwx`'s token is unchanged:** it leaves the reserved key out of its `continue`, since its digest names the wiki, so tokens already printed still resume and new ones look the same.

`ApiResponse.continuation` stays the server's object, without the key.

## Approaches

- **The API address (chosen by the owner, 2027-01-01):** known from `WikiConfig`, so it costs no request, and it is what `mwx` compares.
- **The database name from siteinfo (`ukwiki`), as the December design had it:** it holds when the address changes, but needs a `siteinfo` request before the first token unless the site info is loaded already.

And for the lists:

- **Every pager (my pick):** the lists are the likelier case of a stored token, and the check is the same.
- **Only `wiki.query`, as the December design had it:** smaller, but leaves `AllPages`, `RecentChanges` and the other lists as they are.

## What it does not do

- It does not check the account or the parameters: a token given to another query of the same wiki is the caller's error, as today. `mwx`'s digest covers both.
- One wiki under two addresses (`http` and `https`, a mobile host) counts as two: its token is refused. This goes in core's known gaps.
- `OnWiki`, the tag for values that cross wikis, comes with the pipeline API.

## Tests

- For `pages`, `batches`, `fragments`, a typed list and a raw `wiki.pager`: a token resumes on another `Wiki` of the same address, and on one whose address is spelled another way; it is refused on another wiki with no request sent.
- The key is never among the sent parameters.
- A continuation without the key resumes.
- A list that does not advance still fails with `DecodeError`.
- `mwx`: a token printed before the change resumes, and a new one has no reserved key.

## Pull request

One, in `api/core` and `api/cli`, with the contract in the scaladoc of `Pager` and `Continuation` and in `api/core/CLAUDE.md`. Nothing generated changes.

## Left to the builder

Where the key is added and removed (one helper for the three places is the aim), and the names.
