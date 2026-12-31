/**
 * Reads and changes the wikitext of a page as MediaWiki reads it, for programs in Java and Kotlin.
 *
 * <p>A {@link ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki} tells how wikitext reads there, and
 * gives a {@link ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Page} for any text. No wiki is asked.
 *
 * <p>All classes but {@link ua.org.wikimedia.mediawiki4s.wikitext.javaapi.Wiki.Builder} never change,
 * and many threads may use them at once. No method gives {@code null}, and {@code null} for an
 * argument is refused with a {@link NullPointerException} that names it. Lists and maps cannot be
 * changed.
 */
@NullMarked
package ua.org.wikimedia.mediawiki4s.wikitext.javaapi;

import org.jspecify.annotations.NullMarked;
