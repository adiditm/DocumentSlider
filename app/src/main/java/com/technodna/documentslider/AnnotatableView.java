package com.technodna.documentslider;

/** Viewer page capable of freehand pencil annotations. */
public interface AnnotatableView {
    void setAnnotationMode(boolean enabled, int color, float width);

    boolean undoAnnotation();

    boolean clearAnnotations();

    boolean hasAnnotations();
}
