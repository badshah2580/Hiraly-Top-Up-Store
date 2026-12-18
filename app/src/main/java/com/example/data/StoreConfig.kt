package com.example.data

/**
 * Single internal configuration point for Hiraly's backend endpoint.
 * Update [BACKEND_ENDPOINT] before building a release when moving to a custom domain.
 * Never exposed anywhere in the app UI.
 */
object StoreConfig {
    const val BACKEND_ENDPOINT = "https://example.zhlaundry.com/"
}
