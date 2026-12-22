/**
 * The About page (#213): a public, admin-edited singleton. Depends on nothing in any other module.
 * The {@code proposal} module (#356) reads the page and applies an approved change to it through
 * {@link io.github.tarka1939.mysite.about.AboutPageService}, and nothing else here is for other
 * modules. The Modulith verification test holds that no cycle forms.
 */
package io.github.tarka1939.mysite.about;
