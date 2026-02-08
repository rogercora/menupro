package com.menupro.mesadigital.data.model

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
    val preparationTimeMinutes: Int? = null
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
}

/**
 * Represents a selected variation option.
 */
data class SelectedVariation(
    val variationName: String,
    val optionName: String,
    val additionalPrice: Double = 0.0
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
