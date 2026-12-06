package com.muscat.marketdata.domain.service;


import com.muscat.messaging.event.AssetCreatedEvent;

public interface DataCollectionService {

  void collect(AssetCreatedEvent event);
}
