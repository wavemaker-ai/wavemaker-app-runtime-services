/*******************************************************************************
 * Copyright (C) 2026 WaveMaker, Inc.
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 * http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 ******************************************************************************/
package com.wavemaker.runtime.data.interceptors;

import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.Map;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * The managed entities that an explicit update of the current transaction has asked to be written at the next flush,
 * changed or not, as the update of Hibernate 5 always wrote its entity. Hibernate 7 updates through merge, which writes
 * a row only when its values differ from the stored ones: without this, a save with no changes, or with changes to the
 * children only, would leave the version and the UPDATE-scope values of the entity as they were.
 *
 * <p>Each entity carries an action that runs after the flush that wrote it, such as copying the new version back onto
 * the object the caller passed. The entities are bound to the transaction and removed when it completes, so a pooled
 * thread keeps nothing. Each entity is removed after the flush that wrote it, so later flushes of the same transaction
 * do not write it again.
 */
public final class ExplicitUpdates {

    private static final Object RESOURCE_KEY = new Object();

    private ExplicitUpdates() {
    }

    /**
     * Asks for the entity to be written at the next flush and for the action to run after that flush. Does nothing
     * without transaction synchronization.
     */
    public static void register(Object managedEntity, Runnable afterWrite) {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            return;
        }
        Map<Object, Runnable> entities = current();
        if (entities == null) {
            entities = new IdentityHashMap<>();
            TransactionSynchronizationManager.bindResource(RESOURCE_KEY, entities);
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    TransactionSynchronizationManager.unbindResourceIfPossible(RESOURCE_KEY);
                }
            });
        }
        entities.put(managedEntity, afterWrite);
    }

    static boolean isRegistered(Object entity) {
        Map<Object, Runnable> entities = current();
        return entities != null && entities.containsKey(entity);
    }

    /** Removes the flushed entities and runs their actions. */
    static void written(Iterator<Object> flushedEntities) {
        Map<Object, Runnable> entities = current();
        if (entities == null) {
            return;
        }
        while (flushedEntities.hasNext() && !entities.isEmpty()) {
            Runnable afterWrite = entities.remove(flushedEntities.next());
            if (afterWrite != null) {
                afterWrite.run();
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<Object, Runnable> current() {
        return (Map<Object, Runnable>) TransactionSynchronizationManager.getResource(RESOURCE_KEY);
    }
}
