package com.inzent.apim.utilities.http.caller.execution;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.inzent.apim.utilities.http.caller.config.CallerProperties;
import com.inzent.apim.utilities.http.caller.persistence.CallerStore;
import com.inzent.apim.utilities.http.caller.scenario.Scenario;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import java.net.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;

class RunServiceTest {
	@Test
	void repeatedCancellationLeavesWorkerCleanupUninterrupted()
	{
		RunState.Worker worker = new RunState.Worker(1, new CountDownLatch(1));
		Assertions.assertTrue(worker.start());
		try
		{
			worker.cancel();
			Assertions.assertTrue(Thread.interrupted());
			worker.cancel();
			Assertions.assertFalse(Thread.interrupted());
		}
		finally
		{
			Thread.interrupted();
		}
	}

	@Test
	void firstCancellationDuringCleanupDoesNotInterruptWorker()
	{
		RunState.Worker worker = new RunState.Worker(1, new CountDownLatch(1));
		Assertions.assertTrue(worker.start());
		worker.beginCleanup();
		try
		{
			worker.cancel();
			Assertions.assertFalse(Thread.interrupted());
		}
		finally
		{
			worker.finish(true);
		}
	}

	@Test
	void cancelledScenarioCanRunAgainAfterCleanup() throws Exception
	{
		CountDownLatch received = new CountDownLatch(1);
		CountDownLatch releaseFirst = new CountDownLatch(1);
		AtomicInteger calls = new AtomicInteger();
		this.server.createContext("/", exchange -> {
			try (exchange)
			{
				exchange.getRequestBody().readAllBytes();
				if (calls.getAndIncrement() == 0)
				{
					received.countDown();
					releaseFirst.await(5, TimeUnit.SECONDS);
				}
				exchange.sendResponseHeaders(204, -1);
			}
			catch (InterruptedException e)
			{
				Thread.currentThread().interrupt();
			}
		});
		this.server.start();
		Scenario definition = this.scenario();
		definition.maxWorkers = 1;
		definition.paths.get(0).requestHooks.post = "exchange.success;";
		Scenario saved = this.store.createScenario(definition);
		String first = this.service.start(saved.id, null).get("id").toString();
		try
		{
			Assertions.assertTrue(received.await(5, TimeUnit.SECONDS));
			this.service.cancel(first);
			this.service.cancel(first);
			Assertions.assertEquals("CANCELLED", this.await(first).get("status"));
		}
		finally
		{
			releaseFirst.countDown();
		}
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
		while (this.service.isRunningScenario(saved.id) && System.nanoTime() < deadline)
			Thread.sleep(10);
		Assertions.assertFalse(this.service.isRunningScenario(saved.id));
		Assertions.assertFalse(this.service.degraded());
		String next = this.service.start(saved.id, null).get("id").toString();
		Assertions.assertEquals(2L, ((Number) this.await(next).get("succeeded")).longValue());
	}

    @Test void durationContinuesPastLoopCountAndCompletesNormally()throws Exception{
        server.createContext("/",e->{e.getRequestBody().readAllBytes();e.sendResponseHeaders(204,-1);e.close();});server.start();
        Scenario s=scenario();s.maxWorkers=1;s.executionMode="DURATION";s.durationSeconds=1;s.loopCount=1;s.paths.get(0).payload.contentLength=List.of(64L);s.paths.get(0).delay.mode="FIXED";s.paths.get(0).delay.fixedMillis=100;
        var a=store.createScenario(s);String id=String.valueOf(service.start(a.id,null).get("id"));var run=await(id);
        assertEquals("COMPLETED",run.get("status"));assertEquals("SUCCESS",run.get("outcome"));assertNull(run.get("planned"));assertNull(run.get("remaining"));
        assertTrue(((Number)run.get("completed")).longValue()>1);assertEquals(0L,((Number)run.get("skipped")).longValue());assertEquals(1.0,((Number)run.get("progress")).doubleValue());
        assertTrue(((Number)run.get("executionElapsedMillis")).doubleValue()>=1000);
    }
    @Test void fixedDelayAppliesAcrossLoopBoundaries()throws Exception{
        List<Long> arrivals=new CopyOnWriteArrayList<>();server.createContext("/",e->{e.getRequestBody().readAllBytes();arrivals.add(System.nanoTime());e.sendResponseHeaders(204,-1);e.close();});server.start();
        Scenario s=scenario();s.maxWorkers=1;s.loopCount=3;s.paths.get(0).payload.contentLength=List.of(64L);s.paths.get(0).delay.mode="FIXED";s.paths.get(0).delay.fixedMillis=100;
        var a=store.createScenario(s);var run=await(String.valueOf(service.start(a.id,null).get("id")));
        assertEquals("COMPLETED",run.get("status"));assertEquals(3,arrivals.size());
        for(int i=1;i<arrivals.size();i++)assertTrue(arrivals.get(i)-arrivals.get(i-1)>=90_000_000,"gap too short");
    }
    @Test void durationAllowsCurrentRequestToFinishWithoutStartingAnother()throws Exception{
        AtomicInteger calls=new AtomicInteger();server.createContext("/",e->{e.getRequestBody().readAllBytes();calls.incrementAndGet();try{Thread.sleep(1200);}catch(InterruptedException ignored){}e.sendResponseHeaders(204,-1);e.close();});server.start();
        Scenario s=scenario();s.maxWorkers=1;s.executionMode="DURATION";s.durationSeconds=1;s.paths.get(0).payload.contentLength=List.of(64L);
        var a=store.createScenario(s);var run=await(String.valueOf(service.start(a.id,null).get("id")));
        assertEquals("COMPLETED",run.get("status"));assertEquals(1,calls.get());assertEquals(1L,((Number)run.get("succeeded")).longValue());
    }
    @Test void cancellationDoesNotWaitForAPathDelayToExpire()throws Exception{
        server.createContext("/",e->{e.getRequestBody().readAllBytes();e.sendResponseHeaders(204,-1);e.close();});server.start();
        Scenario s=scenario();s.maxWorkers=1;s.executionMode="DURATION";s.durationSeconds=5;s.paths.get(0).payload.contentLength=List.of(64L);s.paths.get(0).delay.mode="FIXED";s.paths.get(0).delay.fixedMillis=600000;
        var a=store.createScenario(s);String id=String.valueOf(service.start(a.id,null).get("id"));
        long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(3);while(((Number)service.progress(id).get("completed")).longValue()<1&&System.nanoTime()<until)Thread.sleep(10);
        long cancelAt=System.nanoTime();service.cancel(id);var run=await(id);
        assertEquals("CANCELLED",run.get("status"));assertTrue(System.nanoTime()-cancelAt<TimeUnit.SECONDS.toNanos(2));assertEquals(0L,((Number)run.get("inFlight")).longValue());
    }
    @TempDir Path data;
    CallerStore store;RunService service;HttpServer server;
    volatile CountDownLatch beforeFinalWrite,allowFinalWrite;
    @BeforeEach void setup()throws Exception{
        store=new CallerStore(new JdbcTemplate(new DriverManagerDataSource("jdbc:h2:mem:"+UUID.randomUUID()+";DB_CLOSE_DELAY=-1","sa","")),new ObjectMapper().findAndRegisterModules(),data){
            @Override public void saveRun(Map<String,Object> value){
                if(beforeFinalWrite!=null&&Set.of("COMPLETED","FAILED","CANCELLED").contains(value.get("status"))){beforeFinalWrite.countDown();try{allowFinalWrite.await(5,TimeUnit.SECONDS);}catch(InterruptedException e){Thread.currentThread().interrupt();}}
                super.saveRun(value);
            }
        };store.initialize();
        service=new RunService(store,new CallerProperties(data.toString(),2,8,1024*1024,1000,1024*1024*16,7));
        server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.setExecutor(Executors.newCachedThreadPool(r->{Thread t=new Thread(r);t.setDaemon(true);return t;}));
    }
    @AfterEach void cleanup(){if(service!=null)service.close();if(server!=null)server.stop(0);}
    Scenario scenario(){Scenario s=Scenario.example();s.endpointBaseUrl="http://127.0.0.1:"+server.getAddress().getPort();s.maxWorkers=2;s.paths.get(0).payload.contentLength=List.of(64L,128L);return s;}
    Map<String,Object> await(String id)throws Exception{
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(15);
        while(System.nanoTime()<deadline){var r=service.progress(id);if(Set.of("COMPLETED","FAILED","CANCELLED","INTERRUPTED").contains(r.get("status")))return r;Thread.sleep(20);}
        fail("run did not terminate: "+service.progress(id));return null;
    }
    @Test void executesCartesianHooksAndRetainsFailuresOnly()throws Exception{
        AtomicInteger calls=new AtomicInteger();
        server.createContext("/",e->{try{assertEquals("token",e.getRequestHeaders().getFirst("X-Token"));assertEquals("override",new String(e.getRequestBody().readAllBytes()));calls.incrementAndGet();byte[] b="reply".getBytes();e.sendResponseHeaders(201,b.length);e.getResponseBody().write(b);}finally{e.close();}});server.start();
        Scenario s=scenario();s.workerHooks.pre="worker.vars.put('token','token');";s.paths.get(0).requestHooks.pre="exchange.request.setHeader('X-Token',worker.vars.get('token')); exchange.request.body='override';";
        s.paths.get(0).requestHooks.post="exchange.assertSuccess(exchange.response.status == 201, 'status');";
        var a=store.createScenario(s);String id=String.valueOf(service.start(a.id,null).get("id"));var run=await(id);
        assertEquals("COMPLETED",run.get("status"));assertEquals(4L,((Number)run.get("succeeded")).longValue());assertEquals(4,calls.get());
        var results=store.results(id,null,null,0,20);assertEquals(4,results.size());assertNull(results.get(0).get("responseArtifactId"));
    }
    @Test void cancellationAccountsForWorkersNotYetRampedUp()throws Exception{
        CountDownLatch received=new CountDownLatch(1);server.createContext("/",e->{received.countDown();try{Thread.sleep(2000);}catch(Exception ignored){}e.close();});server.start();
        Scenario s=scenario();s.rampUpSeconds=10;s.runTimeoutMillis=20000;s.requestTimeoutMillis=15000;
        var a=store.createScenario(s);String id=String.valueOf(service.start(a.id,"same").get("id"));assertEquals(id,service.start(a.id,"same").get("id"));
        assertThrows(CallerStore.Conflict.class,()->service.start(a.id,null));
        assertTrue(received.await(5,TimeUnit.SECONDS));service.cancel(id);var run=await(id);
        assertEquals("CANCELLED",run.get("status"));
        assertEquals(((Number)run.get("planned")).longValue(),((Number)run.get("completed")).longValue()+((Number)run.get("skipped")).longValue());
        assertEquals(0L,((Number)run.get("inFlight")).longValue());
    }
    @Test void hookFailuresRunPostAndReportBusinessFailure()throws Exception{
        server.createContext("/",e->{e.sendResponseHeaders(500,-1);e.close();});server.start();
        Scenario s=scenario();s.maxWorkers=1;s.bodyRetention="ALL";s.logging.enabled=true;
        s.paths.get(0).pathHooks.pre="worker.vars.put('path','entered');";
        s.paths.get(0).requestHooks.post="exchange.assertSuccess(false,'forced');";
        s.scenarioHooks.post="run.id;";
        var a=store.createScenario(s);String id=String.valueOf(service.start(a.id,null).get("id"));var run=await(id);
        assertEquals("COMPLETED",run.get("status"));assertEquals("WITH_FAILURES",run.get("outcome"));assertEquals(2L,((Number)run.get("failed")).longValue());
        assertTrue(Files.exists(data.resolve("logs").resolve(id).resolve("control.log")));
        assertNotNull(store.results(id,null,null,0,20).get(0).get("requestArtifactId"));
    }
    @Test void lateCancellationCannotRevertFinalStatus()throws Exception{
        server.createContext("/",e->{e.sendResponseHeaders(204,-1);e.close();});server.start();
        Scenario s=scenario();s.maxWorkers=1;
        beforeFinalWrite=new CountDownLatch(1);allowFinalWrite=new CountDownLatch(1);
        var a=store.createScenario(s);String id=String.valueOf(service.start(a.id,null).get("id"));
        try{assertTrue(beforeFinalWrite.await(5,TimeUnit.SECONDS));assertEquals("COMPLETED",service.cancel(id).get("status"));org.junit.jupiter.api.Assertions.assertThrows(CallerStore.Conflict.class,()->service.delete(id));}finally{allowFinalWrite.countDown();}
        assertEquals("COMPLETED",await(id).get("status"));
    }
}
