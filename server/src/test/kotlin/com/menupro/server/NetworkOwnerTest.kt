package com.menupro.server

import com.menupro.server.models.JWTClaims
import com.menupro.server.plugins.JWTConfig
import com.menupro.server.routes.NetworkBranchSummaryDTO
import com.menupro.server.routes.aggregateRevenueByCurrency
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NetworkOwnerTest {

    @Test
    fun aggregateRevenueByCurrency_ukOnly_returnsSingleGbpBucket() {
        val branches = listOf(
            NetworkBranchSummaryDTO(
                id = "1",
                nome = "London Soho",
                pais = "UK",
                moeda = "GBP",
                simboloMoeda = "£",
                faturamento = 120.50,
                pedidosPagos = 4
            ),
            NetworkBranchSummaryDTO(
                id = "2",
                nome = "London Camden",
                pais = "UK",
                moeda = "GBP",
                simboloMoeda = "£",
                faturamento = 79.50,
                pedidosPagos = 6
            )
        )

        val result = aggregateRevenueByCurrency(branches)
        assertEquals(1, result.size)
        val gbp = result.first()
        assertEquals("GBP", gbp.moeda)
        assertEquals("UK", gbp.pais)
        assertEquals("£", gbp.simboloMoeda)
        assertEquals(200.0, gbp.faturamento, 0.001)
        assertEquals(10, gbp.pedidosPagos)
        assertEquals(20.0, gbp.ticketMedio, 0.001)
        assertEquals(2, gbp.lojasCount)
    }

    @Test
    fun aggregateRevenueByCurrency_brOnly_returnsSingleBrlBucket() {
        val branches = listOf(
            NetworkBranchSummaryDTO(
                id = "1",
                nome = "SP Paulista",
                pais = "BR",
                moeda = "BRL",
                simboloMoeda = "R$",
                faturamento = 500.00,
                pedidosPagos = 5
            )
        )

        val result = aggregateRevenueByCurrency(branches)
        assertEquals(1, result.size)
        val brl = result.first()
        assertEquals("BRL", brl.moeda)
        assertEquals("BR", brl.pais)
        assertEquals("R$", brl.simboloMoeda)
        assertEquals(500.0, brl.faturamento, 0.001)
        assertEquals(100.0, brl.ticketMedio, 0.001)
    }

    @Test
    fun aggregateRevenueByCurrency_mixedUkAndBr_neverSumsAcrossCurrencies() {
        val branches = listOf(
            NetworkBranchSummaryDTO(
                id = "1",
                nome = "SP Centro",
                pais = "BR",
                moeda = "BRL",
                simboloMoeda = "R$",
                faturamento = 1000.0,
                pedidosPagos = 10
            ),
            NetworkBranchSummaryDTO(
                id = "2",
                nome = "London Met",
                pais = "UK",
                moeda = "GBP",
                simboloMoeda = "£",
                faturamento = 250.0,
                pedidosPagos = 5
            )
        )

        val result = aggregateRevenueByCurrency(branches)
        assertEquals(2, result.size)
        assertEquals("GBP", result[0].moeda)
        assertEquals(250.0, result[0].faturamento, 0.001)
        assertEquals(50.0, result[0].ticketMedio, 0.001)
        assertEquals("BRL", result[1].moeda)
        assertEquals(1000.0, result[1].faturamento, 0.001)
        assertEquals(100.0, result[1].ticketMedio, 0.001)
    }

    @Test
    fun jwtClaims_preserveOrgIdAndNetworkOwnerFlag() {
        val hasEnvSecret = !System.getenv("JWT_SECRET").isNullOrBlank()
        val hasFileSecret = com.menupro.server.database.DatabaseFactory.loadEnv()["JWT_SECRET"]?.isNotBlank() == true
        if (!hasEnvSecret && !hasFileSecret) {
            return
        }
        val token = JWTConfig.generateToken(
            JWTClaims(
                userId = "00000000-0000-0000-0000-000000000001",
                lojaId = "00000000-0000-0000-0000-000000000002",
                perfil = "admin",
                nome = "Owner Test",
                orgId = "00000000-0000-0000-0000-000000000003",
                isNetworkOwner = true
            )
        )
        val decoded = JWTConfig.getVerifier().verify(token)
        assertEquals("00000000-0000-0000-0000-000000000003", decoded.getClaim("orgId").asString())
        assertTrue(decoded.getClaim("isNetworkOwner").asBoolean())
    }
}

