package com.menupro.mesadigital.data.model

/**
 * Represents a variation option (e.g., "Ao ponto", "+ Bacon").
 */
data class VariationOption(
    val id: String,
    val variationId: String,
    val name: String,
    val description: String? = null,
    val additionalPrice: Double = 0.0,
    val order: Int = 0,
    val available: Boolean = true
)

/**
 * Represents a variation group on a product (e.g., "Ponto da carne", "Adicionais").
 */
data class ProductVariation(
    val id: String,
    val productId: String,
    val name: String,
    val type: String = "radio", // radio, check, select
    val required: Boolean = false,
    val order: Int = 0,
    val options: List<VariationOption> = emptyList()
)

/**
 * Represents a product in the menu.
 */
data class Product(
    val id: String,
    val name: String,
    val description: String,
    val price: Double,
    val category: String,
    val imageUrl: String? = null,
    val available: Boolean = true,
    val preparationTimeMinutes: Int? = null,
    val variations: List<ProductVariation> = emptyList(),
    val originalPrice: Double? = null,
    val featured: Boolean = false,
    val ingredients: String = "",
    val removableIngredients: List<String> = emptyList(),
    val allergens: List<String> = emptyList(),
    val dietaryTags: List<String> = emptyList(),
    val calories: Int? = null
)

/**
 * Represents an item in the cart with quantity.
 */
data class CartItem(
    val product: Product,
    val quantity: Int = 1,
    val notes: String? = null,
    val variations: List<SelectedVariation> = emptyList()
) {
    val totalPrice: Double
        get() = (product.price + variations.sumOf { it.additionalPrice }) * quantity

    val cartKey: String
        get() {
            val varKey = variations
                .sortedBy { it.optionId ?: "${it.variationName}:${it.optionName}" }
                .joinToString("|") { it.optionId ?: "${it.variationName}:${it.optionName}" }
            return "${product.id}#$varKey#${notes?.trim().orEmpty()}"
        }
}

/**
 * Represents a selected variation option.
 */
data class SelectedVariation(
    val variationName: String,
    val optionName: String,
    val additionalPrice: Double = 0.0,
    val optionId: String? = null
)

/**
 * Represents the complete order.
 */
data class Order(
    val id: String? = null,
    val tableNumber: Int,
    val customerName: String,
    val items: List<CartItem>,
    val subtotal: Double,
    val serviceFee: Double = 0.0,
    val discount: Double = 0.0,
    val total: Double,
    val status: OrderStatus = OrderStatus.PENDING,
    val createdAt: Long = System.currentTimeMillis()
)

enum class OrderStatus {
    PENDING,
    PREPARING,
    READY,
    DELIVERED,
    CANCELLED
}
