package com.neural.trigger.sho

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.provider.OpenableColumns
import java.io.InputStreamReader
import org.json.JSONArray
import org.json.JSONObject
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.neural.trigger.sho.ai.AI_SLOTS
import com.neural.trigger.sho.ai.Catalog
import com.neural.trigger.sho.ai.KeyRouter
import com.neural.trigger.sho.ai.ProviderClient
import com.neural.trigger.sho.ai.SEARCH_SLOTS
import com.neural.trigger.sho.ai.SlotInfo
import com.neural.trigger.sho.ai.SlotStore
import com.neural.trigger.sho.ai.TOTAL_SLOTS
import com.neural.trigger.sho.files.CodeBlocks
import com.neural.trigger.sho.files.Workspace
import com.neural.trigger.sho.github.RepoPusher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.neural.trigger.sho.data.ChatMessage
import com.neural.trigger.sho.data.ChatStore
import com.neural.trigger.sho.data.SecurePrefs
import com.neural.trigger.sho.github.GitHubUploader
import com.neural.trigger.sho.custom.ColorMagicPrefs
import com.neural.trigger.sho.overlay.FloatingButtonService
import kotlinx.coroutines.launch

private val bg=Color(0xFF0B1020); private val card=Color(0xFF151D31); private val blue=Color(0xFF4F8CFF); private val muted=Color(0xFF9AA8C4)

class MainActivity:ComponentActivity() {
    override fun onCreate(savedInstanceState:Bundle?) { super.onCreate(savedInstanceState)
        window.statusBarColor=android.graphics.Color.rgb(11,16,32); window.navigationBarColor=android.graphics.Color.rgb(11,16,32)
        setContent { ShoRoot() }
    }
}
@Composable private fun ShoRoot() {
    val ctx= LocalContext.current; val prefs=remember { ctx.getSharedPreferences("sho_ui",Activity.MODE_PRIVATE) }
    var page by remember { mutableStateOf("home") }; var secure by remember { mutableStateOf(prefs.getBoolean("private",false)) }
    SideEffect { (ctx as? Activity)?.window?.setFlags(if(secure) 8192 else 0,8192) }
    MaterialTheme(colorScheme=darkColorScheme(primary=blue,background=bg,surface=card)) {
        Surface(Modifier.fillMaxSize(),color=bg) {
            when(page) {
                "chat" -> ChatScreen { page="home" }
                "settings" -> SettingsScreen(secure,{ secure=it; prefs.edit().putBoolean("private",it).apply() }) { page="home" }
                "modules" -> ModuleScreen { page="home" }
                else -> HomeScreen({page="chat"},{page="settings"},{page="modules"},secure)
            }
        }
    }
}
@Composable private fun HomeScreen(chat:()->Unit,settings:()->Unit,modules:()->Unit,secure:Boolean) {
    Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(18.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("SYSTEM OPTIMIZATION",color=muted,fontSize=12.sp); Text("SHO",color=Color.White,fontSize=36.sp,fontWeight=FontWeight.Bold); Text("Accessibility • NeuroNex AI",color=muted) }
            Box(Modifier.size(56.dp).background(blue,CircleShape),contentAlignment=Alignment.Center) { Text("SHO",color=Color.White,fontWeight=FontWeight.Bold) }
        }
        Card(colors=CardDefaults.cardColors(containerColor=card),shape=RoundedCornerShape(24.dp)) {
            Column(Modifier.padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("NeuroNex AI",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold)
                Text("Chat • Coding • Business • Provider Team",color=muted)
                Button(onClick=chat,modifier=Modifier.fillMaxWidth()) { Icon(Icons.AutoMirrored.Filled.Send,null); Spacer(Modifier.width(8.dp)); Text("Open AI Chat") }
            }
        }
        Tile("Floating Button","Manual accessibility control",Icons.Default.TouchApp,modules)
        Tile("Modules & switches","Optional accessibility features",Icons.Default.Tune,modules)
        Tile("Settings & API keys","Providers • GitHub • privacy",Icons.Default.Settings,settings)
        Text(if(secure) "Private mode: SHO window protected" else "Private mode: OFF",color=muted,fontSize=12.sp)
    }
}
@Composable private fun Tile(title:String,sub:String,icon:androidx.compose.ui.graphics.vector.ImageVector,click:()->Unit) {
    Card(Modifier.fillMaxWidth().clickable { click() },colors=CardDefaults.cardColors(containerColor=card),shape=RoundedCornerShape(18.dp)) {
        Row(Modifier.padding(16.dp),verticalAlignment=Alignment.CenterVertically) {
            Icon(icon,null,tint=blue); Spacer(Modifier.width(14.dp)); Column { Text(title,color=Color.White,fontWeight=FontWeight.SemiBold); Text(sub,color=muted,fontSize=12.sp) }
        }
    }
}
@Composable private fun ChatScreen(back:()->Unit) {
    val ctx=LocalContext.current
    val store=remember { ChatStore(ctx) }
    val ai=remember { ProviderClient(ctx) }
    val scope= rememberCoroutineScope()
    val clipboard=LocalClipboardManager.current
    val chatListState=rememberLazyListState()
    var ids by remember { mutableStateOf(store.ids()) }
    var id by remember { mutableStateOf(ids.firstOrNull() ?: store.newId()) }
    var msgs by remember { mutableStateOf(store.load(id)) }
    var input by remember { mutableStateOf("") }
    var team by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("Local chat history") }
    var historyMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var chatTitle by remember { mutableStateOf("") }
    var fileLabel by remember { mutableStateOf("") }
    var fileText by remember { mutableStateOf("") }
    var web by remember { mutableStateOf(false) }
    var pickDialog by remember { mutableStateOf(false) }
    var pickList by remember { mutableStateOf<List<Workspace.Src>>(emptyList()) }
    var pendingFiles by remember { mutableStateOf<List<CodeBlocks.F>>(emptyList()) }
    val wsName=remember { Workspace.name(ctx) }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                try {
                    val name = ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if(c.moveToFirst()) c.getString(0) else "Selected file" } ?: "Selected file"
                    val mime = ctx.contentResolver.getType(uri).orEmpty()
                    val extension=name.substringAfterLast('.', "").lowercase()
                    val textLike=mime.startsWith("text/") || mime.contains("json") || mime.contains("xml") || mime.contains("kotlin") || mime.contains("javascript") || extension in setOf("kt","kts","java","py","txt","md","xml","json","html","css","js","sh","gradle","yaml","yml","toml","properties","csv")
                    if (textLike) {
                        val text = ctx.contentResolver.openInputStream(uri)?.use { stream ->
                            val reader = InputStreamReader(stream, Charsets.UTF_8)
                            val out = StringBuilder(); val buf = CharArray(4096); var total = 0; var n: Int
                            while (reader.read(buf).also { n=it } > 0 && total < 120_000) {
                                val take = minOf(n, 120_000-total); out.append(buf,0,take); total += take
                            }
                            if(total >= 120_000) out.append("\n\n[SHO note: file content truncated to 120,000 characters to protect memory/context.]" )
                            out.toString()
                        }.orEmpty()
                        fileLabel=name; fileText=text; status="File attached: $name"
                    } else status="Selected file is not plain text ($mime). You can still keep it in Files; text/code import only."
                } catch(e:Exception) { status="File open failed: ${e.message}" }
            }
        }
    }
    val saveAnswer = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) { uri ->
        if(uri!=null) {
            val answer=msgs.lastOrNull { it.role=="assistant" }?.text.orEmpty()
            runCatching { com.neural.trigger.sho.files.SaveFile.write(ctx,uri,answer.toByteArray(Charsets.UTF_8)); status="AI answer saved" }
                .onFailure { status="Save failed: ${it.message}" }
        }
    }
    val exportChat = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if(uri!=null) scope.launch {
            runCatching {
                val json=JSONObject().put("app","System Optimization SHO").put("chatId",id).put("messages",JSONArray().apply {
                    msgs.forEach { put(JSONObject().put("role",it.role).put("text",it.text).put("time",it.time)) }
                }).toString(2).toByteArray(Charsets.UTF_8)
                com.neural.trigger.sho.files.SaveFile.write(ctx,uri,json)
                status="Chat exported"
            }.onFailure { status="Export failed: ${it.message}" }
        }
    }
    fun refreshIds() { ids=store.ids() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal=8.dp,vertical=6.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=back) { Icon(Icons.Default.ArrowBack,null,tint=Color.White) }
            Column(Modifier.weight(1f)) { Text("NeuroNex",color=Color.White,fontSize=21.sp,fontWeight=FontWeight.Bold); Text(status,color=muted,fontSize=11.sp,maxLines=1) }
            Box {
                IconButton(onClick={historyMenu=true}) { Icon(Icons.Default.History,null,tint=Color.White) }
                DropdownMenu(expanded=historyMenu,onDismissRequest={historyMenu=false}) {
                    DropdownMenuItem(text={Text("New chat")},leadingIcon={Icon(Icons.Default.Add,null)},onClick={
                        id=store.newId(); msgs=emptyList(); refreshIds(); historyMenu=false; status="New chat"
                    })
                    DropdownMenuItem(text={Text("Rename this chat")},leadingIcon={Icon(Icons.Default.Edit,null)},onClick={historyMenu=false;chatTitle=store.title(id);renameDialog=true})
                    DropdownMenuItem(text={Text("Delete this chat")},leadingIcon={Icon(Icons.Default.Delete,null)},onClick={historyMenu=false;confirmDelete=true})
                    DropdownMenuItem(text={Text("Export chat JSON")},leadingIcon={Icon(Icons.Default.FileDownload,null)},onClick={historyMenu=false;exportChat.launch("SHO_Chat_${id.take(8)}.json")})
                    DropdownMenuItem(text={Text("Save latest AI answer")},leadingIcon={Icon(Icons.Default.SaveAlt,null)},enabled=msgs.any { it.role=="assistant" },onClick={historyMenu=false;saveAnswer.launch("SHO_AI_Answer.txt")})
                    Divider()
                    ids.take(30).forEach { chatId ->
                        DropdownMenuItem(text={Text(store.title(chatId),maxLines=1)},onClick={
                            id=chatId;msgs=store.load(chatId);historyMenu=false;status="Chat loaded"
                        })
                    }
                }
            }
            IconButton(onClick={id=store.newId();msgs=emptyList();refreshIds();status="New chat"}) { Icon(Icons.Default.Add,null,tint=Color.White) }
        }
        Row(Modifier.padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically) { Text("Bug-Hunt Team",color=muted); Spacer(Modifier.width(6.dp)); Switch(team,{team=it}); Spacer(Modifier.weight(1f)); Text("Web search",color=muted); Spacer(Modifier.width(6.dp)); Switch(web,{web=it}) }
        LaunchedEffect(msgs.size,busy) { if(msgs.isNotEmpty() || busy) { val target=if(busy) msgs.size else (msgs.size-1).coerceAtLeast(0); chatListState.animateScrollToItem(target) } }
        LazyColumn(state=chatListState,modifier=Modifier.weight(1f).fillMaxWidth().padding(horizontal=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            items(msgs,key={it.id}) { m ->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=if(m.role=="user") Arrangement.End else Arrangement.Start) {
                    Surface(color=if(m.role=="user") Color(0xFF244B8D) else card,shape=RoundedCornerShape(18.dp),modifier=Modifier.widthIn(max=340.dp)) {
                        Text(m.text,color=Color.White,modifier=Modifier.padding(14.dp),fontSize=14.sp)
                    }
                    if(m.role=="assistant") Column {
                        IconButton(onClick={clipboard.setText(AnnotatedString(m.text))}) { Icon(Icons.Default.ContentCopy,"Copy answer",tint=blue) }
                        val files=remember(m.id) { CodeBlocks.extract(m.text) }
                        if(files.isNotEmpty()) IconButton(onClick={pendingFiles=files}) { Icon(Icons.Default.SaveAlt,"Save files to project folder",tint=Color(0xFF7BD88F)) }
                    }
                }
            }
            if(busy) item { Text("NeuroNex is working…",color=muted) }
        }
        Surface(color=card,shape=RoundedCornerShape(topStart=22.dp,topEnd=22.dp)) {
            Column(Modifier.imePadding().navigationBarsPadding().padding(8.dp)) {
                if(fileLabel.isNotBlank()) Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Attached: $fileLabel",color=blue,fontSize=12.sp,modifier=Modifier.weight(1f),maxLines=1)
                    TextButton(onClick={fileLabel="";fileText=""}) { Text("Remove") }
                }
                Row(verticalAlignment=Alignment.Bottom) {
                    IconButton(enabled=!busy,onClick={openFile.launch(arrayOf("*/*"))}) { Icon(Icons.Default.AttachFile,null,tint=blue) }
                    IconButton(enabled=!busy,onClick={ scope.launch { pickList=withContext(Dispatchers.IO) { Workspace.sources(ctx,300).filter { Workspace.isText(it.path) } }; pickDialog=true } }) { Icon(Icons.Default.FolderOpen,null,tint=blue) }
                    OutlinedTextField(input,{input=it},modifier=Modifier.weight(1f),placeholder={Text("Message NeuroNex…")},maxLines=5)
                    IconButton(enabled=!busy && (input.isNotBlank() || fileText.isNotBlank()),onClick={
                        val text=input.trim(); input=""
                        val full=if(fileText.isNotBlank()) "$text\n\n[Attached file: $fileLabel]\n$fileText" else text
                        fileLabel="";fileText=""
                        val chatId=id
                        val new=msgs+ChatMessage(role="user",text=full); msgs=new;store.save(chatId,new);refreshIds();busy=true;status="Thinking…"
                        scope.launch {
                            try {
                                val (answer,provider)=ai.reply(new,team,web)
                                val all=new+ChatMessage(role="assistant",text="$answer\n\n— $provider")
                                store.save(chatId,all)
                                if(id==chatId) { msgs=all;status=provider }
                            } catch(e:Exception) {
                                val all=new+ChatMessage(role="assistant",text="Provider error: ${e.message}\nCheck API key, model, quota and connection.")
                                store.save(chatId,all)
                                if(id==chatId) { msgs=all;status="Error" }
                            } finally { busy=false }
                        }
                    }) { Icon(Icons.AutoMirrored.Filled.Send,null,tint=blue) }
                }
                Text("Files are opened only after you choose them. Text import is limited to 120,000 characters. Provider receives the prompt and attached text.",color=muted,fontSize=10.sp)
            }
        }
    }
    if(renameDialog) AlertDialog(
        onDismissRequest={renameDialog=false},
        title={Text("Rename chat")},
        text={OutlinedTextField(chatTitle,{chatTitle=it},label={Text("Chat title")},singleLine=true)},
        confirmButton={TextButton(onClick={store.rename(id,chatTitle);renameDialog=false;refreshIds();status="Chat renamed"}){Text("Save")}},
        dismissButton={TextButton(onClick={renameDialog=false}){Text("Cancel")}}
    )
    if(pickDialog) AlertDialog(
        onDismissRequest={pickDialog=false},
        title={Text("Attach from project folder")},
        text={
            if(pickList.isEmpty()) Text("Project folder not set or has no text files. Set it in Settings → Project folder.")
            else LazyColumn(Modifier.heightIn(max=360.dp)) {
                items(pickList,key={it.path}) { s ->
                    Text(s.path,fontSize=13.sp,modifier=Modifier.fillMaxWidth().clickable {
                        pickDialog=false
                        scope.launch {
                            try { val t=withContext(Dispatchers.IO) { Workspace.readText(s,120_000) }; fileLabel=s.path; fileText=t; status="Attached: ${s.path}" }
                            catch(e:Exception) { status="Attach failed: ${e.message}" }
                        }
                    }.padding(vertical=8.dp))
                }
            }
        },
        confirmButton={TextButton(onClick={pickDialog=false}){Text("Close")}}
    )
    if(pendingFiles.isNotEmpty()) AlertDialog(
        onDismissRequest={pendingFiles=emptyList()},
        title={Text("Save ${pendingFiles.size} file(s)")},
        text={Text(pendingFiles.take(12).joinToString("\n"){it.path}+(if(pendingFiles.size>12) "\n…" else "")+"\n\nProject folder: "+(if(wsName.isBlank()) "NOT SET (Settings → Project folder)" else wsName)+"\nFiles with the same path are overwritten.")},
        confirmButton={Column {
            TextButton(onClick={ val f=pendingFiles; pendingFiles=emptyList(); scope.launch { status="Saving…"; status=saveFiles(ctx,f,false) } }){Text("Save to folder")}
            TextButton(onClick={ val f=pendingFiles; pendingFiles=emptyList(); scope.launch { status="Saving + pushing…"; status=saveFiles(ctx,f,true) } }){Text("Save + push to GitHub")}
        }},
        dismissButton={TextButton(onClick={pendingFiles=emptyList()}){Text("Cancel")}}
    )
    if(confirmDelete) AlertDialog(
        onDismissRequest={confirmDelete=false},
        title={Text("Delete this chat?")},
        text={Text("This chat and its local message history will be deleted from SHO. This cannot be undone.")},
        confirmButton={TextButton(onClick={store.delete(id);confirmDelete=false;refreshIds();id=ids.firstOrNull() ?: store.newId();msgs=store.load(id);status="Chat deleted"}){Text("Delete",color=Color(0xFFE34B4B))}},
        dismissButton={TextButton(onClick={confirmDelete=false}){Text("Cancel")}}
    )
}
private suspend fun saveFiles(ctx:android.content.Context,files:List<CodeBlocks.F>,push:Boolean):String = withContext(Dispatchers.IO) {
    try {
        files.forEach { Workspace.write(ctx,it.path,it.content.toByteArray(Charsets.UTF_8)) }
        Workspace.invalidate()
        if(!push) return@withContext "Saved ${files.size} file(s) to ${Workspace.name(ctx)}"
        val cfg=ctx.getSharedPreferences("sho_ai",0)
        val srcs=files.map { f -> val b=f.content.toByteArray(Charsets.UTF_8); Workspace.Src(f.path,b.size.toLong()) { b } }
        val pusher=RepoPusher(ctx)
        val plan=pusher.plan(cfg.getString("gh_branch","main") ?: "main",cfg.getString("gh_prefix","") ?: "",srcs)
        if(plan.changed.isEmpty()) "Saved. GitHub already has these files." + (if(plan.blocked.isNotEmpty()) " Blocked: "+plan.blocked.joinToString() else "")
        else "Saved. " + pusher.push(plan,"SHO: AI update (${files.size} files)") { } + (if(plan.blocked.isNotEmpty()) " • Blocked: "+plan.blocked.joinToString() else "")
    } catch(e:Exception) { "Failed: ${e.message}" }
}
private fun slotSummary(i:SlotInfo):String {
    if(i.provider.isBlank()) return ""
    val title=Catalog.byId(i.provider)?.title ?: i.provider
    val what=if(i.kind=="search") "search" else i.model
    return (if(i.status=="ok") "✔ " else "• ")+title+" • "+what+(if(i.status!="ok" && i.status.isNotBlank()) " • not verified: "+i.status.take(90) else "")
}
@Composable private fun SettingsScreen(privateMode:Boolean,onPrivacy:(Boolean)->Unit,back:()->Unit) {
    val ctx=LocalContext.current; val slots=remember { SlotStore(ctx) }; val secure=remember { SecurePrefs(ctx) }; val cfg=remember { ctx.getSharedPreferences("sho_ai",0) }
    val scope=rememberCoroutineScope(); val clipboard=LocalClipboardManager.current
    val keys=remember { mutableStateListOf<String>().apply { for(i in 0 until TOTAL_SLOTS) add(slots.key(i)) } }
    val models=remember { mutableStateListOf<String>().apply { for(i in 0 until TOTAL_SLOTS) add(slots.modelOverride(i)) } }
    val status=remember { mutableStateListOf<String>().apply { for(i in 0 until TOTAL_SLOTS) add(slotSummary(slots.info(i))) } }
    var busy by remember { mutableStateOf(false) }; var note by remember { mutableStateOf("") }
    var repo by remember { mutableStateOf(cfg.getString("github_repo","") ?: "") }; var token by remember { mutableStateOf(secure.get("github_token")) }
    var branch by remember { mutableStateOf(cfg.getString("gh_branch","main") ?: "main") }; var prefix by remember { mutableStateOf(cfg.getString("gh_prefix","") ?: "") }
    var wsName by remember { mutableStateOf(Workspace.name(ctx)) }
    var airouterKey by remember { mutableStateOf(secure.get("airouter_api_key")) }
    var airouterModel by remember { mutableStateOf(cfg.getString("airouter_model", "") ?: "") }
    var plan by remember { mutableStateOf<RepoPusher.Plan?>(null) }; var pushConfirm by remember { mutableStateOf(false) }
    var targetPath by remember { mutableStateOf("") }; var selectedFileName by remember { mutableStateOf("") }
    var selectedBytes by remember { mutableStateOf<ByteArray?>(null) }; var singleConfirm by remember { mutableStateOf(false) }
    val pickFolder=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if(uri!=null) { Workspace.setTree(ctx,uri); wsName=Workspace.name(ctx); plan=null; note="Project folder set: $wsName" }
    }
    val choosePushFile=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if(uri!=null) scope.launch {
            runCatching {
                selectedBytes=ctx.contentResolver.openInputStream(uri)?.use { input ->
                    val out=java.io.ByteArrayOutputStream(); val buffer=ByteArray(8192); var total=0; var n:Int
                    while(input.read(buffer).also { n=it }!=-1) { total+=n; require(total<=10*1024*1024) { "File exceeds 10 MB limit" }; out.write(buffer,0,n) }
                    out.toByteArray()
                } ?: error("Could not open file")
                selectedFileName=ctx.contentResolver.query(uri,arrayOf(android.provider.OpenableColumns.DISPLAY_NAME),null,null,null)?.use { c -> if(c.moveToFirst()) c.getString(0) else "selected-file" } ?: "selected-file"
                if(targetPath.isBlank()) targetPath=selectedFileName
                note="Selected $selectedFileName (${selectedBytes?.size ?: 0} bytes)"
            }.onFailure { selectedBytes=null; note="File selection failed: ${it.message}" }
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) { IconButton(onClick=back){Icon(Icons.Default.ArrowBack,null,tint=Color.White)}; Text("Settings",color=Color.White,fontSize=24.sp,fontWeight=FontWeight.Bold) }
        LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)) {
            item { Text("AI keys (encrypted) — paste any AI provider key in an AI box. Box 1 is tried first.",color=blue,fontWeight=FontWeight.Bold) }
            items(AI_SLOTS) { i -> KeySlot("AI key ${i+1}",keys[i],models[i],status[i],{keys[i]=it},{models[i]=it},{keys[i]=clipboard.getText()?.text.orEmpty()}) }
            item {
                Card(colors=CardDefaults.cardColors(containerColor=card),shape=RoundedCornerShape(16.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text("AIRouter Special (India)",color=blue,fontWeight=FontWeight.Bold,fontSize=16.sp)
                        Text("एक AIRouter key से कई कंपनियों के models इस्तेमाल करें। Endpoint fixed है: https://api.airouter.in/v1",color=muted,fontSize=12.sp)
                        OutlinedTextField(
                            value=airouterKey,
                            onValueChange={airouterKey=it},
                            modifier=Modifier.fillMaxWidth(),
                            singleLine=true,
                            label={Text("AIRouter API Key")},
                            placeholder={Text("sk-air-v1-...")},
                            visualTransformation=PasswordVisualTransformation()
                        )
                        OutlinedTextField(
                            value=airouterModel,
                            onValueChange={airouterModel=it},
                            modifier=Modifier.fillMaxWidth(),
                            singleLine=true,
                            label={Text("Model Name / Model ID")},
                            placeholder={Text("anthropic/claude-sonnet-4.5")},
                            supportingText={Text("AIRouter catalog से पूरा provider/model ID डालें, जैसे google/gemini-3-flash या deepseek/deepseek-chat.")}
                        )
                        Button(
                            enabled=!busy,
                            onClick={
                                val cleanKey=KeyRouter.clean(airouterKey)
                                val cleanModel=airouterModel.trim()
                                if(cleanKey.isNotBlank() && !cleanModel.matches(Regex("^[A-Za-z0-9][A-Za-z0-9._-]*/[A-Za-z0-9][A-Za-z0-9._:/-]*$"))) {
                                    note="AIRouter model ID सही format में डालें: provider/model"
                                } else {
                                    secure.put("airouter_api_key",cleanKey)
                                    cfg.edit().putString("airouter_model",cleanModel).apply()
                                    airouterKey=cleanKey
                                    airouterModel=cleanModel
                                    note=if(cleanKey.isBlank()) "AIRouter key हटाई गई। बाकी AI providers वैसे ही रहेंगे।"
                                        else if(cleanModel.isBlank()) "AIRouter key सुरक्षित save हुई। Chat इस्तेमाल करने से पहले Model Name भरें।"
                                        else "AIRouter key और model सुरक्षित save हुए। Chat में AIRouter पहले try होगा; fail होने पर बाकी AI slots fallback होंगे।"
                                }
                            },
                            modifier=Modifier.fillMaxWidth()
                        ) { Text("Save AIRouter Settings") }
                        Text("Key encrypted storage में रहेगी। AIRouter configured होने पर पहले try होगा; error होने पर मौजूदा AI provider fallback चालू रहेगा।",color=muted,fontSize=11.sp)
                    }
                }
            }
            item { Text("Web-search keys (encrypted) — any search provider",color=blue,fontWeight=FontWeight.Bold) }
            items(SEARCH_SLOTS) { j -> val i=AI_SLOTS+j; KeySlot("Search key ${j+1}",keys[i],models[i],status[i],{keys[i]=it},{models[i]=it},{keys[i]=clipboard.getText()?.text.orEmpty()}) }
            item { Button(enabled=!busy,onClick={
                busy=true; note="Checking keys…"
                scope.launch {
                    try {
                        for(i in 0 until TOTAL_SLOTS) { slots.saveKey(i,keys[i]); slots.setModelOverride(i,models[i]); keys[i]=slots.key(i) }
                        for(i in 0 until TOTAL_SLOTS) {
                            if(keys[i].isBlank()) { status[i]=""; slots.saveInfo(i,SlotInfo()); continue }
                            status[i]="… checking"
                            val d=withContext(Dispatchers.IO) { KeyRouter.detect(keys[i],i>=AI_SLOTS) }
                            val p=d.first; val res=d.second
                            if(p!=null) {
                                val info=SlotInfo(p.id,if(p.isSearch) "search" else "chat",res.model.ifBlank{p.defModel},p.base,if(res.ok) "ok" else res.msg)
                                slots.saveInfo(i,info); status[i]=slotSummary(info)
                            } else { slots.saveInfo(i,SlotInfo()); status[i]="✘ "+res.msg }
                            if(p!=null && !res.ok) status[i]="✘ "+res.msg
                        }
                        note="Keys saved. ✔ = verified, ✘ = fix the key. Search keys use 1 test search."
                    } catch(e:Exception) { note="Key check failed: ${e.message}" } finally { busy=false }
                }
            },modifier=Modifier.fillMaxWidth()){Text("Save & Verify all keys")} }
            item { Text("Unknown key format? Select provider manually by prefixing the key, e.g. deepseek:YOUR_KEY or jina:YOUR_KEY. Unknown formats are never sent to provider endpoints automatically; only the selected provider is tested.",color=muted,fontSize=11.sp) }
            item { Text("Project folder & GitHub",color=blue,fontWeight=FontWeight.Bold) }
            item { OutlinedButton(onClick={pickFolder.launch(null)},modifier=Modifier.fillMaxWidth()){Text(if(wsName.isBlank()) "Choose project folder" else "Project folder: $wsName • change")} }
            item { OutlinedTextField(repo,{repo=it},label={Text("owner/repository")},singleLine=true,modifier=Modifier.fillMaxWidth()) }
            item { OutlinedTextField(token,{token=it},label={Text("Fine-grained token")},singleLine=true,modifier=Modifier.fillMaxWidth(),visualTransformation=PasswordVisualTransformation()) }
            item { OutlinedTextField(branch,{branch=it},label={Text("Branch (e.g. main)")},singleLine=true,modifier=Modifier.fillMaxWidth()) }
            item { OutlinedTextField(prefix,{prefix=it},label={Text("Folder inside repo (blank = repo root)")},singleLine=true,modifier=Modifier.fillMaxWidth()) }
            item { Button(onClick={ secure.put("github_token",com.neural.trigger.sho.github.KeyClean.token(token)); cfg.edit().putString("github_repo",repo.trim()).putString("gh_branch",branch.trim()).putString("gh_prefix",prefix.trim()).apply(); note="GitHub settings saved" },modifier=Modifier.fillMaxWidth()){Text("Save GitHub settings")} }
            item { Button(enabled=!busy && repo.contains("/") && wsName.isNotBlank(),onClick={
                busy=true; note="Comparing folder with GitHub…"
                secure.put("github_token",com.neural.trigger.sho.github.KeyClean.token(token)); cfg.edit().putString("github_repo",repo.trim()).putString("gh_branch",branch.trim()).putString("gh_prefix",prefix.trim()).apply()
                scope.launch {
                    try {
                        val srcs=withContext(Dispatchers.IO) { Workspace.sources(ctx,600) }
                        val p=RepoPusher(ctx).plan(branch.trim(),prefix.trim(),srcs)
                        plan=p
                        note="${p.changed.size} to push • ${p.items.size-p.changed.size} unchanged • ${p.blocked.size} blocked • ${p.skipped.size} skipped"
                    } catch(e:Exception) { plan=null; note="Check failed: ${e.message}" } finally { busy=false }
                }
            },modifier=Modifier.fillMaxWidth()){Text("1) Check project folder vs GitHub")} }
            val pl=plan
            if(pl!=null) {
                if(pl.blocked.isNotEmpty()) item { Text("Blocked (never pushed):\n"+pl.blocked.take(8).joinToString("\n"),color=Color(0xFFE3A34B),fontSize=12.sp) }
                if(pl.skipped.isNotEmpty()) item { Text("Skipped:\n"+pl.skipped.take(5).joinToString("\n"),color=muted,fontSize=12.sp) }
                item { Button(enabled=!busy && pl.changed.isNotEmpty(),onClick={pushConfirm=true},modifier=Modifier.fillMaxWidth()){Text("2) Push ${pl.changed.size} changed file(s) as one commit")} }
            }
            item { Text("Single file (optional)",color=blue,fontWeight=FontWeight.Bold) }
            item { OutlinedTextField(targetPath,{targetPath=it},label={Text("Repository file path")},singleLine=true,modifier=Modifier.fillMaxWidth()) }
            item { OutlinedButton(onClick={choosePushFile.launch(arrayOf("*/*"))},modifier=Modifier.fillMaxWidth()){Text(if(selectedFileName.isBlank()) "Choose one file from phone" else "Selected: $selectedFileName • Choose another")} }
            item { Button(enabled=selectedBytes!=null && targetPath.isNotBlank() && repo.contains("/"),onClick={singleConfirm=true},modifier=Modifier.fillMaxWidth()){Text("Review & push this one file")} }
            item { Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text("Private mode",color=Color.White);Text("Screenshot protection for SHO app window only",color=muted,fontSize=12.sp)};Switch(privateMode,onPrivacy)} }
            item { Text(note,color=Color(0xFF7BD88F)) }
            item { Text("Folder push never deletes remote files, skips .git/build/APK files, and blocks files that look like they contain keys or tokens. Never paste API keys into chat.",color=muted,fontSize=12.sp) }
        }
    }
    val pl2=plan
    if(pushConfirm && pl2!=null) AlertDialog(
        onDismissRequest={pushConfirm=false},
        title={Text("Push ${pl2.changed.size} file(s)?")},
        text={Text(pl2.changed.take(15).joinToString("\n"){it.repoPath}+(if(pl2.changed.size>15) "\n…" else "")+"\n\nTo ${pl2.repo} @ ${pl2.branch} as one commit. Existing files with the same path are replaced; nothing is deleted.")},
        confirmButton={TextButton(onClick={
            pushConfirm=false; busy=true
            scope.launch {
                try { note=RepoPusher(ctx).push(pl2,"SHO: update ${pl2.changed.size} file(s)") { note=it }; plan=null }
                catch(e:Exception) { note="GitHub push failed: ${e.message}" } finally { busy=false }
            }
        }){Text("Push")}},
        dismissButton={TextButton(onClick={pushConfirm=false}){Text("Cancel")}}
    )
    if(singleConfirm) AlertDialog(
        onDismissRequest={singleConfirm=false},
        title={Text("Confirm GitHub upload")},
        text={Text("Upload $selectedFileName to $repo / ${branch.trim()} at $targetPath? Existing file may be replaced. Only this selected file will be pushed.")},
        confirmButton={TextButton(onClick={
            singleConfirm=false
            val bytes=selectedBytes
            if(bytes!=null) scope.launch {
                note="Uploading to GitHub…"
                cfg.edit().putString("github_repo",repo.trim()).apply(); secure.put("github_token",com.neural.trigger.sho.github.KeyClean.token(token))
                runCatching { GitHubUploader(ctx).upload(targetPath,bytes,"SHO: update $targetPath",branch.trim()) }
                    .onSuccess { note=it }
                    .onFailure { note="GitHub push failed: ${it.message}" }
            }
        }){Text("Push file")}},
        dismissButton={TextButton(onClick={singleConfirm=false}){Text("Cancel")}}
    )
}
@Composable private fun KeySlot(label:String,value:String,model:String,status:String,onValue:(String)->Unit,onModel:(String)->Unit,onPaste:()->Unit) {
    var show by remember { mutableStateOf(false) }; var adv by remember { mutableStateOf(false) }
    Card(colors=CardDefaults.cardColors(containerColor=card),shape=RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(12.dp),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(label,color=Color.White,fontWeight=FontWeight.SemiBold,modifier=Modifier.weight(1f))
                TextButton(onClick=onPaste){Text("Paste")}
                TextButton(onClick={show=!show}){Text(if(show) "Hide" else "Show")}
                TextButton(onClick={onValue("");onModel("")}){Text("Clear")}
            }
            OutlinedTextField(value,onValue,modifier=Modifier.fillMaxWidth(),singleLine=true,placeholder={Text("Paste any API key")},
                visualTransformation=if(show) VisualTransformation.None else PasswordVisualTransformation())
            if(status.isNotBlank()) Text(status,fontSize=12.sp,color=if(status.startsWith("✔")) Color(0xFF7BD88F) else if(status.startsWith("✘")) Color(0xFFE34B4B) else muted)
            TextButton(onClick={adv=!adv}){Text(if(adv) "Hide model" else "Model (optional)")}
            if(adv) OutlinedTextField(model,onModel,modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Model override (blank = auto)")})
        }
    }
}
@Composable private fun ModuleScreen(back:()->Unit) {
    val ctx=LocalContext.current
    var msg by remember { mutableStateOf("") }
    var colorMagic by remember { mutableStateOf(ColorMagicPrefs.enabled(ctx)) }
    var selectedColor by remember { mutableIntStateOf(ColorMagicPrefs.color(ctx)) }
    // SHO_THREE_FEATURES_PATCH
    val navPrefs = remember { ctx.getSharedPreferences("sho_navigation_panel", 0) }
    var navEnabled by remember { mutableStateOf(navPrefs.getBoolean("enabled", false)) }
    val gesturePrefs = remember { ctx.getSharedPreferences("sho_gesture_optimizer", 0) }
    var gestureProfile by remember { mutableStateOf(com.neural.trigger.sho.access.GestureOptimizer.profile(ctx)) }
    var gestureMotion by remember { mutableStateOf(com.neural.trigger.sho.access.GestureOptimizer.motion(ctx)) }
    var scanReport by remember { mutableStateOf("No image scanned yet.") }
    val scanImage = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            scanReport = runCatching {
                val bitmap = ctx.contentResolver.openInputStream(uri)?.use { android.graphics.BitmapFactory.decodeStream(it) }
                    ?: error("Image could not be opened")
                try {
                    val report = com.neural.trigger.sho.custom.PixelAccessibilityScanner.scan(bitmap)
                    "Scanned ${report.width}×${report.height}; ${report.scannedPixels} pixels.\n" +
                        if (report.detections.isEmpty()) "No matching regions found." else report.detections.take(8).joinToString("\n") {
                            "Score ${it.score}% • ${it.pixels}px • [${it.left},${it.top}]–[${it.right},${it.bottom}]"
                        }
                } finally { bitmap.recycle() }
            }.getOrElse { "Scan failed: ${it.message}" }
        }
    }
    val colorOptions = listOf(
        "Blue" to 0xFF2A66DC.toInt(),
        "Green" to 0xFF19A974.toInt(),
        "Purple" to 0xFF8B5CF6.toInt(),
        "Orange" to 0xFFF08A24.toInt(),
        "Red" to 0xFFE34B4B.toInt(),
        "White" to 0xFFF4F6FA.toInt()
    )
    fun refreshOverlay() {
        ctx.sendBroadcast(Intent(FloatingButtonService.ACTION_REFRESH_BUTTON).setPackage(ctx.packageName))
    }
    Column(Modifier.fillMaxSize().padding(18.dp),verticalArrangement=Arrangement.spacedBy(14.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically){
            IconButton(onClick=back){Icon(Icons.Default.ArrowBack,null,tint=Color.White)}
            Text("Accessibility Modules",color=Color.White,fontSize=22.sp,fontWeight=FontWeight.Bold)
        }
        Card(colors=CardDefaults.cardColors(containerColor=card)) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Text("Floating Button + Manual Swipe",color=Color.White,fontWeight=FontWeight.Bold)
                Text("Drag to move; long-press to lock/unlock; tap triggers a user-initiated upward swipe. Position is saved. No background pixel scanning.",color=muted)
                Button(onClick={
                    if(!Settings.canDrawOverlays(ctx)) {
                        ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${ctx.packageName}")))
                        msg="Allow overlay permission, then tap Start again."
                    } else {
                        if(android.os.Build.VERSION.SDK_INT>=26) ctx.startForegroundService(Intent(ctx,FloatingButtonService::class.java)) else ctx.startService(Intent(ctx,FloatingButtonService::class.java))
                        msg="Start requested."
                    }
                },modifier=Modifier.fillMaxWidth()){Text("Start Floating Button")}
                OutlinedButton(onClick={ctx.stopService(Intent(ctx,FloatingButtonService::class.java));msg="Stopped"},modifier=Modifier.fillMaxWidth()){Text("Stop Floating Button")}
                Button(onClick={ctx.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))},modifier=Modifier.fillMaxWidth()){Text("Enable Accessibility Service")}
            }
        }
        Card(colors=CardDefaults.cardColors(containerColor=card)) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Color Magic",color=Color.White,fontWeight=FontWeight.Bold)
                        Text("Manual floating-button color customization",color=muted,fontSize=12.sp)
                    }
                    Switch(checked=colorMagic,onCheckedChange={
                        colorMagic=it
                        ColorMagicPrefs.setEnabled(ctx,it)
                        refreshOverlay()
                    })
                }
                Text(if(colorMagic) "Enabled: selected color is applied to SHO button." else "Disabled: default blue button color is used.",color=muted,fontSize=12.sp)
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
                    colorOptions.take(3).forEach { (name,argb) ->
                        Button(onClick={
                            selectedColor=argb
                            ColorMagicPrefs.setColor(ctx,argb)
                            refreshOverlay()
                        },colors=ButtonDefaults.buttonColors(containerColor=Color(argb)),modifier=Modifier.weight(1f)) {
                            Text(name,color=if(argb==0xFFF4F6FA.toInt()) Color.Black else Color.White,fontSize=11.sp)
                        }
                    }
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp),modifier=Modifier.fillMaxWidth()) {
                    colorOptions.drop(3).forEach { (name,argb) ->
                        Button(onClick={
                            selectedColor=argb
                            ColorMagicPrefs.setColor(ctx,argb)
                            refreshOverlay()
                        },colors=ButtonDefaults.buttonColors(containerColor=Color(argb)),modifier=Modifier.weight(1f)) {
                            Text(name,color=if(argb==0xFFF4F6FA.toInt()) Color.Black else Color.White,fontSize=11.sp)
                        }
                    }
                }
                Text("Selected: ${colorOptions.firstOrNull { it.second==selectedColor }?.first ?: "Custom"}",color=muted,fontSize=12.sp)
            }
        }
        Card(colors=CardDefaults.cardColors(containerColor=card)) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Text("Custom Navigation Panel",color=Color.White,fontWeight=FontWeight.Bold)
                Text("Separate draggable Back / Home / Recent / Notifications panel. Accessibility Service and overlay permission are required.",color=muted,fontSize=12.sp)
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text("Enable navigation panel",color=Color.White,modifier=Modifier.weight(1f))
                    Switch(checked=navEnabled,onCheckedChange={ enabled ->
                        navEnabled=enabled; navPrefs.edit().putBoolean("enabled",enabled).apply(); refreshOverlay()
                        if(enabled && !Settings.canDrawOverlays(ctx)) {
                            ctx.startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:${ctx.packageName}")))
                            msg="Allow overlay permission, then restart Floating Button."
                        }
                    })
                }
                Text("Panel appears with the Floating Button service. Drag its title to move it.",color=muted,fontSize=11.sp)
            }
        }
        Card(colors=CardDefaults.cardColors(containerColor=card)) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Text("Gesture Optimizer Profiles",color=Color.White,fontWeight=FontWeight.Bold)
                Text("Profiles change the duration of SHO's manual swipe only; they do not automate touch or change Android system sensitivity.",color=muted,fontSize=12.sp)
                OutlinedTextField(gestureProfile,{ value -> gestureProfile=value.uppercase(); com.neural.trigger.sho.access.GestureOptimizer.setProfile(ctx,gestureProfile) },modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Profile: A1 / B0 / B1 / B2 / B4 / C4 / S0")})
                OutlinedTextField(gestureMotion,{ value -> gestureMotion=value.uppercase(); com.neural.trigger.sho.access.GestureOptimizer.setMotion(ctx,gestureMotion) },modifier=Modifier.fillMaxWidth(),singleLine=true,label={Text("Motion: STATIC / SLOW / MEDIUM / FAST / APPROACH / RETREAT / LOW / FLAT / PEAK")})
                Text("Active: $gestureProfile • $gestureMotion • ${com.neural.trigger.sho.access.GestureOptimizer.durationMs(ctx)} ms",color=muted,fontSize=12.sp)
            }
        }
        Card(colors=CardDefaults.cardColors(containerColor=card)) {
            Column(Modifier.padding(16.dp),verticalArrangement=Arrangement.spacedBy(9.dp)) {
                Text("Pixel Accessibility Scanner",color=Color.White,fontWeight=FontWeight.Bold)
                Text("Choose an image or screenshot manually. The scanner analyses that image only; it does not watch or capture the live screen.",color=muted,fontSize=12.sp)
                Button(onClick={scanImage.launch("image/*")},modifier=Modifier.fillMaxWidth()){Text("Choose image and scan")}
                Text(scanReport,color=muted,fontSize=11.sp)
            }
        }
        Text(msg,color=muted)
    }
}

