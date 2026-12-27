package dev.lotwise.core.exchange

import dev.lotwise.core.exchange.Sector.Agriculture
import dev.lotwise.core.exchange.Sector.Consumer
import dev.lotwise.core.exchange.Sector.Energy
import dev.lotwise.core.exchange.Sector.Finance
import dev.lotwise.core.exchange.Sector.Health
import dev.lotwise.core.exchange.Sector.Materials
import dev.lotwise.core.exchange.Sector.Media
import dev.lotwise.core.exchange.Sector.Mining
import dev.lotwise.core.exchange.Sector.Property
import dev.lotwise.core.exchange.Sector.Technology
import dev.lotwise.core.exchange.Sector.Telecom
import dev.lotwise.core.exchange.Sector.Transport
import dev.lotwise.core.model.Price
import dev.lotwise.core.model.StockCode

/** All stocks of the exchange, from the cheapest to the most expensive one. */
val STOCKS: List<Stock> = listOf(
    // Below 200.
    stock("GWMBL", "Gwimbola Farms", Agriculture, 64, tradesPer1000Steps = 450),
    stock("NVTSI", "Nuvetsi Stores", Consumer, 92, tradesPer1000Steps = 150),
    stock("ELQRA", "Elquora Towers", Property, 118, tradesPer1000Steps = 600),
    stock("IQRND", "Iqorand Media", Media, 147, tradesPer1000Steps = 250),
    stock("MZNKO", "Mizzenko Fisheries", Agriculture, 176, tradesPer1000Steps = 100),
    stock("KRZUM", "Karzumi Nickel", Mining, 198, tradesPer1000Steps = 700),
    // 200 to below 500.
    stock("FDROS", "Fendrosa Property", Property, 224, tradesPer1000Steps = 300),
    stock("SKRVL", "Skarvello Airlines", Transport, 276, tradesPer1000Steps = 500),
    stock("PLVNX", "Pluvonix Software", Technology, 318, tradesPer1000Steps = 350),
    stock("WXOLI", "Wexolli Snacks", Consumer, 372, tradesPer1000Steps = 200),
    stock("ULVSA", "Ulvessa Gas", Energy, 434, tradesPer1000Steps = 400),
    stock("THRNL", "Thrennel Insurance", Finance, 486, tradesPer1000Steps = 120),
    // 500 to below 2,000.
    stock("CUVQO", "Cuviqo Digital", Technology, 540, tradesPer1000Steps = 650),
    stock("RVNDI", "Rovundi Logistics", Transport, 685, tradesPer1000Steps = 250),
    stock("BRMVK", "Brumvik Cement", Materials, 860, tradesPer1000Steps = 300),
    stock("AMBRV", "Ambrovar Plantations", Agriculture, 1_075, tradesPer1000Steps = 350),
    stock("DRVNC", "Drovanic Energy", Energy, 1_320, tradesPer1000Steps = 550),
    stock("JLVXA", "Jolvexa Clinics", Health, 1_565, tradesPer1000Steps = 150),
    stock("XNDVR", "Xandivar Telecom", Telecom, 1_890, tradesPer1000Steps = 600),
    // 2,000 to below 5,000.
    stock("ESKBR", "Eskubra Finance", Finance, 2_150, tradesPer1000Steps = 400),
    stock("ZPLKA", "Zupelka Dairy", Consumer, 2_640, tradesPer1000Steps = 200),
    stock("OMBRL", "Ombrelin Land", Property, 3_080, tradesPer1000Steps = 250),
    stock("GRNDV", "Grondavel Mining", Mining, 3_560, tradesPer1000Steps = 500),
    stock("HXMRA", "Hexomira Pharma", Health, 4_230, tradesPer1000Steps = 300),
    stock("QUORB", "Quorbet Power", Energy, 4_920, tradesPer1000Steps = 350),
    // 5,000 and above.
    stock("VLUND", "Velundra Bank", Finance, 5_450, tradesPer1000Steps = 650),
    stock("IVRNT", "Ivrenta Hospitals", Health, 6_875, tradesPer1000Steps = 150),
    stock("TZQIN", "Tazquin Systems", Technology, 8_300, tradesPer1000Steps = 450),
    stock("NOMBR", "Nombrasa Foods", Consumer, 11_250, tradesPer1000Steps = 250),
    stock("PHXIT", "Phexite Minerals", Materials, 24_600, tradesPer1000Steps = 100),
)

private fun stock(
    code: String,
    name: String,
    sector: Sector,
    startPrice: Int,
    tradesPer1000Steps: Int,
) = Stock(StockCode(code), name, sector, Price(startPrice), tradesPer1000Steps)
