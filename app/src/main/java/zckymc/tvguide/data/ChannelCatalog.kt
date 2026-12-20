package zckymc.tvguide.data

data class CatalogChannel(
    /** Stable tvguide identity; never use a provider's mutable XMLTV id as state. */
    val id: String,
    val xmlTvId: String,
    val number: Int,
    val displayName: String,
    val providerLabel: String,
    val accentArgb: Long,
    val logoUri: String?,
    val provider: ProviderApp,
    val channelUri: String? = null,
    val terrestrialLcn: Int? = null,
    val category: GuideCategory = GuideCategory.ENTERTAINMENT,
)

object ChannelCatalog {
    private fun nowChannelUri(serviceKey: Int): String =
        "https://tv.client.ott.sky.com/?deeplinkData=%7B%22serviceKey%22%3A%22$serviceKey%22%2C%22type%22%3A%22LINEAR_CHANNEL%22%2C%22action%22%3A%22PLAY%22%7D"

    private fun channel(
        id: String,
        number: Int,
        name: String,
        label: String,
        accent: Long,
        provider: ProviderApp,
        channelUri: String? = null,
        terrestrialLcn: Int? = null,
        category: GuideCategory = GuideCategory.ENTERTAINMENT,
        xmlTvId: String = id,
    ) = CatalogChannel(
        id = id,
        xmlTvId = xmlTvId,
        number = number,
        displayName = name,
        providerLabel = label,
        accentArgb = accent,
        logoUri = ChannelLogoCatalog.logoFor(id),
        provider = provider,
        channelUri = channelUri,
        terrestrialLcn = terrestrialLcn,
        category = category,
    )

    val channels = listOf(
        channel("bbc-one", 1, "BBC One", "BBC iPlayer", 0xFFEF476FL, ProviderRegistry.bbc, "https://www.bbc.co.uk/iplayer/live/bbcone", terrestrialLcn = 1),
        channel("bbc-two", 2, "BBC Two", "BBC iPlayer", 0xFFF59E0BL, ProviderRegistry.bbc, "https://www.bbc.co.uk/iplayer/live/bbctwo", terrestrialLcn = 2),
        channel("itv1", 3, "ITV1", "ITVX", 0xFF06D6A0L, ProviderRegistry.itvx, "https://www.itv.com/watch?channel=itv", terrestrialLcn = 3),
        channel("channel-4", 4, "Channel 4", "Channel 4", 0xFF4CC9F0L, ProviderRegistry.channel4, "https://www.channel4.com/now/c4", terrestrialLcn = 4),
        channel("five", 5, "5", "5", 0xFFB5179EL, ProviderRegistry.five, "https://www.channel5.com/live/channel-5", terrestrialLcn = 5),
        channel("itv2", 6, "ITV2", "ITVX", 0xFF06D6A0L, ProviderRegistry.itvx, "https://www.itv.com/watch?channel=itv2", terrestrialLcn = 6),
        channel("bbc-four", 9, "BBC Four", "BBC iPlayer", 0xFFF59E0BL, ProviderRegistry.bbc, "https://www.bbc.co.uk/iplayer/live/bbcfour", terrestrialLcn = 9),
        channel("itv3", 10, "ITV3", "ITVX", 0xFF09B89BL, ProviderRegistry.itvx, "https://www.itv.com/watch?channel=itv3", terrestrialLcn = 10),
        channel("sky-mix", 11, "Sky Mix", "NOW Entertainment", 0xFF2CC9B7L, ProviderRegistry.now, nowChannelUri(1831), terrestrialLcn = 11),
        channel("e4", 13, "E4", "Channel 4", 0xFF49B8E8L, ProviderRegistry.channel4, terrestrialLcn = 13),
        channel("film4", 14, "Film4", "Channel 4", 0xFF6C8ACEL, ProviderRegistry.channel4, terrestrialLcn = 14, category = GuideCategory.MOVIES),
        channel("more4", 18, "More4", "Channel 4", 0xFF338FA8L, ProviderRegistry.channel4, terrestrialLcn = 18),
        channel("5usa", 21, "5USA", "5", 0xFFB5179EL, ProviderRegistry.five, terrestrialLcn = 21),
        channel("bbc-three", 23, "BBC Three", "BBC iPlayer", 0xFFEF476FL, ProviderRegistry.bbc, "https://www.bbc.co.uk/iplayer/live/bbcthree", terrestrialLcn = 23),
        channel("itv4", 26, "ITV4", "ITVX", 0xFF0EA97AL, ProviderRegistry.itvx, "https://www.itv.com/watch?channel=itv4", terrestrialLcn = 26),
        channel("itv-quiz", 28, "ITV Quiz", "ITVX", 0xFF157FB5L, ProviderRegistry.itvx, terrestrialLcn = 28),
        channel("5star", 32, "5STAR", "5", 0xFFD43D80L, ProviderRegistry.five, terrestrialLcn = 32),
        channel("5action", 33, "5ACTION", "5", 0xFFAD493DL, ProviderRegistry.five, terrestrialLcn = 33),
        channel("sky-arts", 36, "Sky Arts", "NOW Entertainment", 0xFFE05A8AL, ProviderRegistry.now, nowChannelUri(4063), terrestrialLcn = 36),
        channel("5select", 46, "5SELECT", "5", 0xFF7D67B0L, ProviderRegistry.five, terrestrialLcn = 46),
        channel("4seven", 49, "4seven", "Channel 4", 0xFF4CC9F0L, ProviderRegistry.channel4, terrestrialLcn = 49),
        channel("cbbc", 201, "CBBC", "BBC iPlayer", 0xFF42A5F5L, ProviderRegistry.bbc, terrestrialLcn = 201, category = GuideCategory.KIDS),
        channel("cbeebies", 202, "CBeebies", "BBC iPlayer", 0xFFFFC44DL, ProviderRegistry.bbc, terrestrialLcn = 202, category = GuideCategory.KIDS),
        channel("bbc-news", 231, "BBC News", "BBC iPlayer", 0xFFB71C1CL, ProviderRegistry.bbc, terrestrialLcn = 231, category = GuideCategory.NEWS),
        channel("bbc-parliament", 232, "BBC Parliament", "BBC iPlayer", 0xFF6D4C9EL, ProviderRegistry.bbc, terrestrialLcn = 232, category = GuideCategory.NEWS),

        channel("sky-one", 101, "Sky One", "NOW Entertainment", 0xFF8E7DBEL, ProviderRegistry.now, nowChannelUri(4061)),
        channel("sky-atlantic", 102, "Sky Atlantic", "NOW Entertainment", 0xFF7768AAL, ProviderRegistry.now, nowChannelUri(4053)),
        channel("sky-witness", 103, "Sky Witness", "NOW Entertainment", 0xFF6750A4L, ProviderRegistry.now, nowChannelUri(4066)),
        channel("sky-comedy", 104, "Sky Comedy", "NOW Entertainment", 0xFFB05CC6L, ProviderRegistry.now, nowChannelUri(1143)),
        channel("sky-scifi", 105, "Sky Sci-Fi", "NOW Entertainment", 0xFF536DFEL, ProviderRegistry.now, nowChannelUri(4074)),
        channel("sky-documentaries", 106, "Sky Documentaries", "NOW Entertainment", 0xFF738290L, ProviderRegistry.now, nowChannelUri(1136), category = GuideCategory.DOCUMENTARY),
        channel("sky-crime", 107, "Sky Crime", "NOW Entertainment", 0xFFB83B5EL, ProviderRegistry.now, nowChannelUri(1212)),
        channel("sky-nature", 108, "Sky Nature", "NOW Entertainment", 0xFF44A87CL, ProviderRegistry.now, nowChannelUri(1165), category = GuideCategory.DOCUMENTARY),
        channel("sky-news", 109, "Sky News", "NOW Entertainment", 0xFFB51F2EL, ProviderRegistry.now, nowChannelUri(4050), category = GuideCategory.NEWS),
        channel("sky-history", 110, "Sky History", "NOW Entertainment", 0xFFC7924CL, ProviderRegistry.now, nowChannelUri(4086), category = GuideCategory.DOCUMENTARY),
        channel("mtv", 113, "MTV", "NOW Entertainment", 0xFFE83283L, ProviderRegistry.now, nowChannelUri(3831)),
        channel("comedy-central", 114, "Comedy Central", "NOW Entertainment", 0xFF6E64C8L, ProviderRegistry.now, nowChannelUri(4056)),
    )

    val byId = channels.associateBy { it.id }
    val byXmlTvId = channels.associateBy { it.xmlTvId }
}
