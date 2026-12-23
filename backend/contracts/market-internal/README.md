# market-data 내부 API 계약

market-data 의 내부 API 응답을 고정한 JSON 이다. 주는 쪽과 부르는 쪽이 같은 파일을 테스트로 읽는다.

| 파일 | 경로 | 주는 쪽 테스트 | 부르는 쪽 테스트 |
|---|---|---|---|
| `price.json` | `/api/internal/market/price/{symbol}` | market-data `InternalMarketContractTest` | 공용 `StockPriceDto` · chat `MarketClient.quote` |
| `ohlc-range.json` | `/api/internal/market/ohlc/{symbol}/range` | 같음 | 공용 `OHLCPriceDto` · chat `MarketClient.bars` |
| `dividend.json` | `/api/internal/market/dividend/{symbol}` | 같음 | trade · backtest `DividendDto` · chat `MarketClient.dividends` |
| `fx.json` | `/api/internal/market/fx/latest` · `/fx/{date}` | 같음 | 공용 `FxRateDto` · backtest `FxRateDto` · chat `MarketClient.fx` |
| `ohlc.json` | `/api/internal/market/ohlc/{symbol}` | 같음 | trade 공용 `StockPriceDto` · 공용 `OHLCPriceDto` |
| `prices.json` | `/api/internal/market/prices` | 같음 | trade 공용 `StockPriceDto` |
| `splits.json` | `/api/internal/market/splits/{symbol}` | 같음 | trade `SplitDto` |
| `fx-bulk.json` | `/api/internal/market/fx/bulk` | 같음 | trade · backtest 날짜별 환율 |
| `fx-range.json` | `/api/internal/market/fx/range` | 같음 | 공용 `FxRateRangeDto` |

응답 칸을 바꾸면 이 파일을 같이 고치고, 부르는 쪽 테스트가 깨지는지로 호출자 영향을 확인한다.
