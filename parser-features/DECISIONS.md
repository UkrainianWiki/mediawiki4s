# Known gaps of the comparison of parsers

How the page is made, with its rules, stands in the [README](README.md). Here is what is known to be less than right and was left for later.

- **A right answer that shows nothing may count as one that tells.** `is_telling` in `expansion.py` leaves out the cases whose answer is nothing, 0 or a word like `nil`. The answer to `{{NAMESPACE:}}|{{NAMESPACE:[[}}` is nothing and then the broken call as it is written, and the second half makes it count as telling, though a parser without the name may give the same. Twenty names of titles and namespaces have such a case. By it a parser may have a name "partly" that it has not: rWikiText has eight of its 22 names in part so (`namespace`, `subjectspace`, `talkspace`, `talkpagename` and their forms for addresses). The rule is the same for all parsers. How much each gains by it was not counted. Found by the review of 2026-12-31.
