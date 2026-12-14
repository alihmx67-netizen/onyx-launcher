package net.onyx.loader.pipeline;

/** Pipeline stages (system 2), used for stage logs and timings. */
public enum PipelineStage {
    DISCOVER,
    PARSE_METADATA,
    VALIDATE,
    RESOLVE_DEPENDENCIES,
    SORT,
    LOAD_CLASSES,
    INSTANTIATE_ENTRYPOINTS,
    LIFECYCLE
}
