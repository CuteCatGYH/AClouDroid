package app.acloudroid.qwq.feature.photos.ai.model

import app.acloudroid.qwq.data.settings.AiVisionTier

enum class AiModelPackId {
    VISION_FACE_PET,
    VISION_BALANCED,
    VISION_FLAGSHIP_FACE,
    VISION_FLAGSHIP_PET,
    OCR_CH_EN,
    SEMANTIC_SIGLIP2
}

data class AiModelFileSpec(
    val packIds: Set<AiModelPackId>,
    val id: String,
    val localRelativePath: String,
    val repoId: String,
    val remotePath: String,
    val sizeBytes: Long,
    val sha256: String
) {
    fun downloadUrl(mirrorBaseUrl: String): String {
        val base = mirrorBaseUrl.trim().trimEnd('/')
        return "$base/$repoId/resolve/main/$remotePath"
    }
}

object AiModelCatalog {

    // ---- Tier 1: Lightweight (~18.8 MB) ----

    val SCRFD_DET = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_FACE_PET),
        id = "det_500m",
        localRelativePath = "vision_face_pet/det_500m.onnx",
        repoId = "WePrompt/buffalo_sc",
        remotePath = "det_500m.onnx",
        sizeBytes = 2_524_817L,
        sha256 = "5e4447f50245bbd7966bd6c0fa52938c61474a04ec7def48753668a9d8b4ea3a"
    )

    val MOBILE_FACENET = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_FACE_PET),
        id = "w600k_mbf",
        localRelativePath = "vision_face_pet/w600k_mbf.onnx",
        repoId = "WePrompt/buffalo_sc",
        remotePath = "w600k_mbf.onnx",
        sizeBytes = 13_616_099L,
        sha256 = "9cc6e4a75f0e2bf0b1aed94578f144d15175f357bdc05e815e5c4a02b319eb4f"
    )

    val PET_YOLO_DET = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_FACE_PET),
        id = "yolov10n_int8",
        localRelativePath = "vision_face_pet/yolov10n_int8.onnx",
        repoId = "onnx-community/yolov10n",
        remotePath = "onnx/model_int8.onnx",
        sizeBytes = 2_650_684L,
        sha256 = "81c48fd65516dd8b58c9b4f3e8922e8b4b08b63b30dae9a57173552b1f7751fa"
    )

    // ---- Tier 2 (Balanced ~198 MiB) & Shared Upgraded Detectors ----

    val SCRFD_DET_10G = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_BALANCED, AiModelPackId.VISION_FLAGSHIP_FACE),
        id = "det_10g",
        localRelativePath = "vision_balanced/det_10g.onnx",
        repoId = "WePrompt/buffalo_l",
        remotePath = "det_10g.onnx",
        sizeBytes = 16_923_827L,
        sha256 = "5838f7fe053675b1c7a08b633df49e7af5495cee0493c7dcf6697200b85b5b91"
    )

    val ARCFACE_R50 = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_BALANCED),
        id = "w600k_r50",
        localRelativePath = "vision_balanced/w600k_r50.onnx",
        repoId = "WePrompt/buffalo_l",
        remotePath = "w600k_r50.onnx",
        sizeBytes = 174_383_860L,
        sha256 = "4c06341c33c2ca1f86781dab0e829f88ad5b64be9fba56e56bc9ebdefc619e43"
    )

    val PET_YOLO_M_DET = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_BALANCED, AiModelPackId.VISION_FLAGSHIP_FACE),
        id = "yolov10m_int8",
        localRelativePath = "vision_balanced/yolov10m_int8.onnx",
        repoId = "onnx-community/yolov10m",
        remotePath = "onnx/model_int8.onnx",
        sizeBytes = 15_864_732L,
        sha256 = "fa8c2fde46ce602ec8e0e8136f02d00a3013bfa7bb313b58044e9b119340f3de"
    )

    // ---- Tier 3 Flagship Optional Packs ----

    val GLINTR100 = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_FLAGSHIP_FACE),
        id = "glintr100",
        localRelativePath = "vision_flagship/glintr100.onnx",
        repoId = "immich-app/antelopev2",
        remotePath = "recognition/model.onnx",
        sizeBytes = 260_665_334L,
        sha256 = "4ab1d6435d639628a6f3e5008dd4f929edf4c4124b1a7169e1048f9fef534cdf"
    )

    val DINOV2_BASE_PET = AiModelFileSpec(
        packIds = setOf(AiModelPackId.VISION_FLAGSHIP_PET),
        id = "dinov2_base_int8",
        localRelativePath = "vision_flagship/dinov2_base_int8.onnx",
        repoId = "onnx-community/dinov2-base",
        remotePath = "onnx/model_int8.onnx",
        sizeBytes = 90_967_836L,
        sha256 = "86fd90db3d32b725815dffc88a191c8d7d97a6bc551c33fa8d6e35c15367e99f"
    )

    // ---- OCR & Semantic Search ----

    val OCR_DET = AiModelFileSpec(
        packIds = setOf(AiModelPackId.OCR_CH_EN),
        id = "ppocrv4_det",
        localRelativePath = "ocr_ch_en/ch_PP-OCRv4_det_infer.onnx",
        repoId = "SWHL/RapidOCR",
        remotePath = "PP-OCRv4/ch_PP-OCRv4_det_infer.onnx",
        sizeBytes = 4_745_517L,
        sha256 = "d2a7720d45a54257208b1e13e36a8479894cb74155a5efe29462512d42f49da9"
    )

    val OCR_CLS = AiModelFileSpec(
        packIds = setOf(AiModelPackId.OCR_CH_EN),
        id = "ppocr_cls",
        localRelativePath = "ocr_ch_en/ch_ppocr_mobile_v2.0_cls_infer.onnx",
        repoId = "SWHL/RapidOCR",
        remotePath = "PP-OCRv1/ch_ppocr_mobile_v2.0_cls_infer.onnx",
        sizeBytes = 585_532L,
        sha256 = "e47acedf663230f8863ff1ab0e64dd2d82b838fceb5957146dab185a89d6215c"
    )

    val OCR_REC = AiModelFileSpec(
        packIds = setOf(AiModelPackId.OCR_CH_EN),
        id = "ppocrv4_rec",
        localRelativePath = "ocr_ch_en/ch_PP-OCRv4_rec_infer.onnx",
        repoId = "SWHL/RapidOCR",
        remotePath = "PP-OCRv4/ch_PP-OCRv4_rec_infer.onnx",
        sizeBytes = 10_857_958L,
        sha256 = "48fc40f24f6d2a207a2b1091d3437eb3cc3eb6b676dc3ef9c37384005483683b"
    )

    val SIGLIP2_VISION = AiModelFileSpec(
        packIds = setOf(AiModelPackId.SEMANTIC_SIGLIP2),
        id = "siglip2_vision_int8",
        localRelativePath = "semantic_siglip2/vision_model_int8.onnx",
        repoId = "onnx-community/siglip2-base-patch16-224-ONNX",
        remotePath = "onnx/vision_model_int8.onnx",
        sizeBytes = 94_553_333L,
        sha256 = "0dd31785a2713f1113ef2272472165c69d580473dae38d7b47568ac587795e70"
    )

    val SIGLIP2_TEXT = AiModelFileSpec(
        packIds = setOf(AiModelPackId.SEMANTIC_SIGLIP2),
        id = "siglip2_text_int8",
        localRelativePath = "semantic_siglip2/text_model_int8.onnx",
        repoId = "onnx-community/siglip2-base-patch16-224-ONNX",
        remotePath = "onnx/text_model_int8.onnx",
        sizeBytes = 283_438_275L,
        sha256 = "3a0603d3a00c05a80a6ded4743c16aaac7b1e62cdcc7e362e7ce418659b96400"
    )

    val SIGLIP2_TOKENIZER = AiModelFileSpec(
        packIds = setOf(AiModelPackId.SEMANTIC_SIGLIP2),
        id = "siglip2_tokenizer",
        localRelativePath = "semantic_siglip2/tokenizer.model",
        repoId = "onnx-community/siglip2-base-patch16-224-ONNX",
        remotePath = "tokenizer.model",
        sizeBytes = 4_241_003L,
        sha256 = "61a7b147390c64585d6c3543dd6fc636906c9af3865a5548f27f31aee1d4c8e2"
    )

    val allFiles: List<AiModelFileSpec> = listOf(
        SCRFD_DET, MOBILE_FACENET, PET_YOLO_DET,
        SCRFD_DET_10G, ARCFACE_R50, PET_YOLO_M_DET,
        GLINTR100, DINOV2_BASE_PET,
        OCR_DET, OCR_CLS, OCR_REC,
        SIGLIP2_VISION, SIGLIP2_TEXT, SIGLIP2_TOKENIZER
    )

    fun visionPackForTier(tier: AiVisionTier): AiModelPackId = when (tier) {
        AiVisionTier.LIGHTWEIGHT -> AiModelPackId.VISION_FACE_PET
        AiVisionTier.BALANCED -> AiModelPackId.VISION_BALANCED
        AiVisionTier.FLAGSHIP -> AiModelPackId.VISION_FLAGSHIP_FACE
    }

    fun filesForPack(packId: AiModelPackId): List<AiModelFileSpec> =
        allFiles.filter { packId in it.packIds }

    fun totalBytesForPack(packId: AiModelPackId): Long =
        filesForPack(packId).sumOf { it.sizeBytes }
}
