package com.technodna.documentslider;

/**
 * One page of the viewer pager.
 * <ul>
 * <li>page &lt; 0: the whole document (image, Word file, or a PDF shown as a scrolling page stack)</li>
 * <li>page &gt;= 0: a single PDF page (slide mode)</li>
 * </ul>
 */
public final class Slide {
    public final MediaItem item;
    /** Index of the document in the viewer's item list. */
    public final int doc;
    public final int page;
    public final int pageCount;
    /** Page to scroll to when a PDF is opened in scroll mode (consumed once). */
    public int hint;

    public Slide(MediaItem item, int doc, int page, int pageCount) {
        this.item = item;
        this.doc = doc;
        this.page = page;
        this.pageCount = pageCount;
    }
}
